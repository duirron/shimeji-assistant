package com.group_finity.mascot.assistant;

import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The connection to your server's Aizen hub (integrations/hub, in Coolify). This computer
 * connects to it by itself, only outgoing over HTTPS, like a browser: there is nothing to
 * install or open. Through the hub the Aizens of your computers talk to each other, a
 * computer that is off can be woken up (the hub learns this computer's MAC address from
 * here), and the hub's notices (builds) arrive.
 *
 * Commands come by long polling: GET /poll waits on the server until there is something to
 * do; each command is run and answered with POST /reply.
 */
final class ServerLink
{
    private static final Logger log = Logger.getLogger( ServerLink.class.getName( ) );

    /** What the link needs from the assistant. */
    interface Handler
    {
        /** Runs a command another computer sent; returns the answer. */
        String run( String action, AssistantAction.Args args );

        /** The names of the computers the server knows changed. */
        void computers( List<String> names );

        /**
         * The server's panel deactivated this Aizen (it keeps trying, for when it is
         * reactivated) or removed it (it stops).
         */
        void lostAccess( boolean removed, String message );

        /** This computer was waiting to be approved in the panel, and now it is. */
        void approved( );

        /** The server has this version of Shimeji-ee (said at every answer, also when it is the same). */
        void version( Updater.Version version );
    }

    private final String url;
    private final String token;
    private final String name;
    private final Handler handler;
    private final HttpClient http;
    private final ExecutorService runner = Executors.newSingleThreadExecutor( r ->
    {
        final Thread thread = new Thread( r, "Shimeji server commands" );
        thread.setDaemon( true );
        return thread;
    } );

    private volatile boolean running;
    private volatile Thread poller;
    private boolean deactivated;
    /** Joined with the password, but nobody approved it in the panel yet. */
    private boolean waiting;
    private static final long APPROVAL_MILLIS = 10_000;
    private List<String> computers = List.of( );

    ServerLink( final String url, final String token, final String name, final Handler handler )
    {
        this.url = url.endsWith( "/" ) ? url.substring( 0, url.length( ) - 1 ) : url;
        this.token = token;
        this.name = name;
        this.handler = handler;
        http = client( url );
    }

    /**
     * Without HTTPS (a server on the home network) Java would ask to change the connection to
     * HTTP/2, which the hub takes for a WebSocket: there, plain HTTP/1.1.
     */
    private static HttpClient client( final String url )
    {
        return HttpClient.newBuilder( ).connectTimeout( Duration.ofSeconds( 10 ) )
                         .version( url.startsWith( "https:" ) ? HttpClient.Version.HTTP_2 : HttpClient.Version.HTTP_1_1 ).build( );
    }

    boolean isConfigured( )
    {
        return url.startsWith( "http" ) && token.length( ) >= 16 && !name.isBlank( );
    }

    void start( )
    {
        if( !isConfigured( ) || running )
        {
            return;
        }
        running = true;
        final Thread thread = new Thread( this::pollLoop, "Shimeji server link" );
        thread.setDaemon( true );
        poller = thread;
        thread.start( );
    }

    /** Ends at once, also a request or a wait under way: a new link takes its place. */
    void stop( )
    {
        running = false;
        final Thread thread = poller;
        if( thread != null )
        {
            thread.interrupt( );
        }
        runner.shutdown( ); // a command under way still answers
    }

    // ---------------------------------------------------------------- receiving

    private void pollLoop( )
    {
        final String mac = mac( );
        final String query = "/poll?nome=" + encode( name ) + ( mac.isEmpty( ) ? "" : "&mac=" + encode( mac ) )
                             + "&versao=" + Updater.currentBuild( );
        long backoff = 5_000;
        boolean connected = false;
        while( running )
        {
            try
            {
                final HttpRequest request = HttpRequest.newBuilder( URI.create( url + query ) )
                        .timeout( Duration.ofSeconds( 45 ) )
                        .header( "Authorization", "Bearer " + token )
                        .GET( ).build( );
                final HttpResponse<String> response = http.send( request, HttpResponse.BodyHandlers.ofString( StandardCharsets.UTF_8 ) );
                if( response.statusCode( ) == 401 )
                {
                    log.warning( "This Aizen was removed from the server" );
                    running = false;
                    handler.lostAccess( true, message( response.body( ), "Este Aizen foi removido do servidor." ) );
                    return;
                }
                if( response.statusCode( ) == 403 && isWaiting( response.body( ) ) )
                {
                    if( !waiting )
                    {
                        log.info( "Waiting to be approved in the server's panel" );
                        waiting = true;
                    }
                    connected = false;
                    Thread.sleep( APPROVAL_MILLIS );
                    continue;
                }
                if( response.statusCode( ) == 403 )
                {
                    if( !deactivated )
                    {
                        log.warning( "This Aizen was deactivated in the server's panel" );
                        deactivated = true;
                        handler.lostAccess( false, message( response.body( ), "Este Aizen foi desativado no painel do servidor." ) );
                    }
                    connected = false;
                    Thread.sleep( 5 * 60_000 ); // until it is reactivated
                    continue;
                }
                deactivated = false;
                if( response.statusCode( ) != 200 )
                {
                    throw new java.io.IOException( "HTTP " + response.statusCode( ) );
                }
                if( !connected )
                {
                    log.log( Level.INFO, "Connected to the server {0} as \"{1}\"", new Object[ ] { url, name } );
                    connected = true;
                }
                backoff = 5_000;
                if( waiting )
                {
                    waiting = false;
                    handler.approved( );
                }
                handle( JsonParser.parseString( response.body( ) ).getAsJsonObject( ) );
            }
            catch( final InterruptedException e )
            {
                Thread.currentThread( ).interrupt( );
                return;
            }
            catch( final Exception e )
            {
                if( connected )
                {
                    log.log( Level.WARNING, "Lost the connection to the server: {0}", e.toString( ) );
                }
                connected = false;
                try
                {
                    Thread.sleep( backoff );
                }
                catch( final InterruptedException interrupted )
                {
                    Thread.currentThread( ).interrupt( );
                    return;
                }
                backoff = Math.min( 60_000, backoff * 2 );
            }
        }
    }

    private void handle( final JsonObject answer )
    {
        final JsonElement list = answer.get( "computadores" );
        if( list != null && list.isJsonArray( ) )
        {
            final List<String> names = new ArrayList<>( );
            for( final JsonElement element : list.getAsJsonArray( ) )
            {
                final String other = element.getAsString( );
                if( !other.equalsIgnoreCase( name ) )
                {
                    names.add( other );
                }
            }
            Collections.sort( names );
            if( !names.equals( computers ) )
            {
                computers = List.copyOf( names );
                handler.computers( computers );
            }
        }
        final JsonElement version = answer.get( "versao" );
        if( version != null && version.isJsonObject( ) )
        {
            final JsonObject v = version.getAsJsonObject( );
            handler.version( new Updater.Version( string( v, "numero" ), string( v, "sha256" ), string( v, "assinatura" ), string( v, "notas" ) ) );
        }
        final JsonElement commands = answer.get( "comandos" );
        if( commands == null || !commands.isJsonArray( ) )
        {
            return;
        }
        for( final JsonElement element : ( JsonArray ) commands )
        {
            final JsonObject command = element.getAsJsonObject( );
            runner.execute( ( ) -> run( command ) );
        }
    }

    private void run( final JsonObject command )
    {
        String reply;
        try
        {
            reply = handler.run( string( command, "acao" ),
                                 new AssistantAction.Args( string( command, "texto" ), string( command, "de" ),
                                                           string( command, "titulo" ), string( command, "humor" ) ) );
        }
        catch( final RuntimeException e )
        {
            log.log( Level.WARNING, "Command from the server failed", e );
            reply = "Deu erro ao fazer isso.";
        }
        final JsonObject body = new JsonObject( );
        body.addProperty( "id", string( command, "id" ) );
        body.addProperty( "resposta", reply );
        post( "/reply", body, 10 );
    }

    // ---------------------------------------------------------------- asking

    /** Asks another computer to run an action; blocks until it answers (some seconds). */
    String send( final String to, final String action, final String text )
    {
        final JsonObject body = new JsonObject( );
        body.addProperty( "para", to );
        body.addProperty( "acao", action );
        body.addProperty( "de", name );
        if( text != null )
        {
            body.addProperty( "texto", text );
        }
        return post( "/send", body, 20 );
    }

    String wake( final String computer )
    {
        final JsonObject body = new JsonObject( );
        body.addProperty( "computador", computer );
        body.addProperty( "de", name );
        return post( "/wake", body, 15 );
    }

    /** Starts showing this computer to whoever the server says is asking. Blocks until connected. */
    void openRemote( final String session, final String by, final Runnable ended ) throws java.io.IOException
    {
        RemoteHost.open( this, by, url, token, session, ended );
    }

    /** The address of the page that shows (and controls) another computer; or a sentence saying why not. */
    String remotePage( final String computer )
    {
        final JsonObject body = new JsonObject( );
        body.addProperty( "para", computer );
        final String reply = post( "/tela", body, 15 );
        return reply.startsWith( "/tela#" ) ? url + reply : reply;
    }

    /** Downloads the newest version published on the server. */
    void downloadVersion( final java.nio.file.Path to ) throws java.io.IOException, InterruptedException
    {
        final HttpResponse<java.nio.file.Path> response = http.send(
                HttpRequest.newBuilder( URI.create( url + "/versao/arquivo" ) ).timeout( Duration.ofMinutes( 15 ) )
                           .header( "Authorization", "Bearer " + token ).build( ),
                HttpResponse.BodyHandlers.ofFile( to ) );
        if( response.statusCode( ) != 200 )
        {
            throw new java.io.IOException( "HTTP " + response.statusCode( ) );
        }
    }

    /** Hears how much of a file has gone; stops the sending by throwing. */
    interface SendProgress
    {
        void sent( long bytes, long total ) throws java.io.IOException;
    }

    /** Sends a file to another computer, or to the panel. Blocks until it is all on the server; returns what to tell the user. */
    String sendFile( final java.nio.file.Path file, final String to, final SendProgress progress ) throws java.io.IOException
    {
        if( !isConfigured( ) )
        {
            return "Não estou ligado ao servidor. Clique em mim com o botão direito > Conectar ao servidor.";
        }
        final HttpResponse<String> response = upload( file, to, "", progress );
        return message( response.body( ), response.statusCode( ) == 404 ? "O servidor ainda não sabe passar arquivos." : "O servidor respondeu com erro " + response.statusCode( ) + "." );
    }

    /** Sends a file that was copied, to be pasted on the other side. @return its number, the same on both sides */
    String sendCopied( final java.nio.file.Path file, final String to, final SendProgress progress ) throws java.io.IOException
    {
        final HttpResponse<String> response = upload( file, to, "&uso=colar", progress );
        try
        {
            return JsonParser.parseString( response.body( ) ).getAsJsonObject( ).get( "id" ).getAsString( );
        }
        catch( final RuntimeException e )
        {
            throw new java.io.IOException( message( response.body( ), "O servidor respondeu com erro " + response.statusCode( ) + "." ) );
        }
    }

    private HttpResponse<String> upload( final java.nio.file.Path file, final String to, final String use, final SendProgress progress ) throws java.io.IOException
    {
        final long size = java.nio.file.Files.size( file );
        try( java.io.InputStream in = java.nio.file.Files.newInputStream( file ) )
        {
            final java.io.InputStream counted = new java.io.FilterInputStream( in )
            {
                private long sent;

                @Override
                public int read( final byte[ ] buffer, final int offset, final int length ) throws java.io.IOException
                {
                    final int count = super.read( buffer, offset, length );
                    sent += Math.max( 0, count );
                    progress.sent( Math.min( sent, size ), size );
                    return count;
                }
            };
            return http.send(
                    HttpRequest.newBuilder( URI.create( url + "/arquivo?para=" + encode( to ) + "&nome=" + encode( file.getFileName( ).toString( ) ) + use ) )
                               .timeout( Duration.ofHours( 1 ) ).header( "Authorization", "Bearer " + token ).header( "Content-Type", "application/octet-stream" )
                               .POST( HttpRequest.BodyPublishers.fromPublisher( HttpRequest.BodyPublishers.ofInputStream( ( ) -> counted ), size ) ).build( ),
                    HttpResponse.BodyHandlers.ofString( StandardCharsets.UTF_8 ) );
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
            throw new java.io.IOException( e );
        }
    }

    /** Downloads a file that another computer sent to this one. */
    void downloadFile( final String id, final java.nio.file.Path to ) throws java.io.IOException, InterruptedException
    {
        final HttpResponse<java.nio.file.Path> response = http.send(
                HttpRequest.newBuilder( URI.create( url + "/arquivo/" + id ) ).timeout( Duration.ofHours( 1 ) )
                           .header( "Authorization", "Bearer " + token ).build( ),
                HttpResponse.BodyHandlers.ofFile( to ) );
        if( response.statusCode( ) != 200 )
        {
            throw new java.io.IOException( "HTTP " + response.statusCode( ) );
        }
    }

    /** The file arrived (or is not wanted): the server can delete it. */
    void fileDone( final String id, final boolean received )
    {
        post( "/arquivo/" + id + ( received ? "/recebido" : "/recusado" ), new JsonObject( ), 15 );
    }

    String brokenBuilds( )
    {
        return ask( "/builds" );
    }

    /** Who got the panel's password wrong lately. */
    String panelSecurity( )
    {
        return ask( "/seguranca" );
    }

    String serverStatus( )
    {
        return ask( "/status" );
    }

    private String ask( final String path )
    {
        // Without a server there is no address to make the request with
        return isConfigured( ) ? call( HttpRequest.newBuilder( URI.create( url + path ) ).GET( ), 15 )
                               : "Não estou ligado ao servidor. Clique em mim com o botão direito > Conectar ao servidor.";
    }

    private String post( final String path, final JsonObject body, final int seconds )
    {
        return call( HttpRequest.newBuilder( URI.create( url + path ) )
                .header( "Content-Type", "application/json; charset=utf-8" )
                .POST( HttpRequest.BodyPublishers.ofString( body.toString( ), StandardCharsets.UTF_8 ) ), seconds );
    }

    private String call( final HttpRequest.Builder request, final int seconds )
    {
        if( !isConfigured( ) )
        {
            return "Não estou ligado ao servidor. Clique em mim com o botão direito > Conectar ao servidor.";
        }
        try
        {
            final HttpResponse<String> response = http.send( request.timeout( Duration.ofSeconds( seconds ) )
                    .header( "Authorization", "Bearer " + token ).build( ), HttpResponse.BodyHandlers.ofString( StandardCharsets.UTF_8 ) );
            final JsonObject json = JsonParser.parseString( response.body( ) ).getAsJsonObject( );
            return json.has( "resposta" ) ? json.get( "resposta" ).getAsString( ) : "O servidor respondeu com erro " + response.statusCode( ) + ".";
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
            return "Não consegui falar com o servidor.";
        }
        catch( final Exception e )
        {
            log.log( Level.WARNING, "Server request failed", e );
            return "Não consegui falar com o servidor. Ele está no ar?";
        }
    }

    private static boolean isWaiting( final String body )
    {
        try
        {
            final JsonElement value = JsonParser.parseString( body ).getAsJsonObject( ).get( "aguardando" );
            return value != null && value.getAsBoolean( );
        }
        catch( final RuntimeException e )
        {
            return false;
        }
    }

    /**
     * Result of joining the server: the token, or the reason it failed.
     *
     * @param needsCode the password is right, the code of the authenticator app is missing or wrong
     * @param waiting the token only works after somebody approves this computer in the panel
     */
    record Login( String token, String error, boolean needsCode, boolean waiting )
    {
        static Login failed( final String error )
        {
            return new Login( null, error, false, false );
        }
    }

    /**
     * Joins the server with its password and gets the token. Blocks a few seconds.
     *
     * @param code of the authenticator app; null before asking for it, empty to be approved in the panel instead
     */
    static Login login( final String url, final String name, final String password, final String code )
    {
        final String base = url.endsWith( "/" ) ? url.substring( 0, url.length( ) - 1 ) : url;
        final JsonObject body = new JsonObject( );
        body.addProperty( "nome", name );
        body.addProperty( "senha", password );
        body.addProperty( "etapas", true );
        if( code != null )
        {
            body.addProperty( code.isEmpty( ) ? "aprovar" : "codigo", code.isEmpty( ) ? "sim" : code );
        }
        try
        {
            final HttpResponse<String> response = client( url ).send( HttpRequest.newBuilder( URI.create( base + "/login" ) )
                    .timeout( Duration.ofSeconds( 20 ) )
                    .header( "Content-Type", "application/json; charset=utf-8" )
                    .POST( HttpRequest.BodyPublishers.ofString( body.toString( ), StandardCharsets.UTF_8 ) ).build( ),
                    HttpResponse.BodyHandlers.ofString( StandardCharsets.UTF_8 ) );
            final JsonObject json = JsonParser.parseString( response.body( ) ).getAsJsonObject( );
            if( response.statusCode( ) == 200 && json.has( "token" ) )
            {
                return new Login( json.get( "token" ).getAsString( ), null, false, json.has( "aguardando" ) );
            }
            return new Login( null, json.has( "resposta" ) ? json.get( "resposta" ).getAsString( ) : "O servidor recusou (" + response.statusCode( ) + ").",
                              json.has( "codigo" ), false );
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
            return Login.failed( "Não consegui falar com o servidor." );
        }
        catch( final Exception e )
        {
            log.log( Level.WARNING, "Login to the server failed", e );
            return Login.failed( "Não consegui falar com o servidor. O endereço está certo e ele está no ar?" );
        }
    }

    // ---------------------------------------------------------------- helpers

    private static String message( final String body, final String fallback )
    {
        try
        {
            return JsonParser.parseString( body ).getAsJsonObject( ).get( "resposta" ).getAsString( );
        }
        catch( final RuntimeException e )
        {
            return fallback;
        }
    }

    private static String string( final JsonObject json, final String key )
    {
        final JsonElement value = json.get( key );
        return value == null || value.isJsonNull( ) || value.getAsString( ).isEmpty( ) ? null : value.getAsString( );
    }

    private static String encode( final String value )
    {
        return URLEncoder.encode( value, StandardCharsets.UTF_8 );
    }

    /**
     * The MAC address of this computer's network card (cable preferred: Wake-on-LAN rarely
     * works over Wi-Fi), so the server can turn it on. Empty if none is found.
     */
    static String mac( )
    {
        String best = "";
        int bestScore = -1;
        try
        {
            for( final NetworkInterface net : Collections.list( NetworkInterface.getNetworkInterfaces( ) ) )
            {
                final byte[] address = net.getHardwareAddress( );
                if( !net.isUp( ) || net.isLoopback( ) || net.isVirtual( ) || address == null || address.length != 6 )
                {
                    continue;
                }
                final String label = ( net.getName( ) + " " + net.getDisplayName( ) ).toLowerCase( Locale.ROOT );
                if( label.matches( ".*(virtual|vmware|hyper-v|vethernet|vbox|tailscale|vpn|tap|tun|bluetooth|loopback|wsl|docker).*" ) )
                {
                    continue;
                }
                final boolean hasIpv4 = net.inetAddresses( ).anyMatch( a -> a instanceof Inet4Address && a.isSiteLocalAddress( ) );
                final boolean wireless = label.matches( ".*(wi-?fi|wireless|wlan|802\\.11).*" );
                final int score = ( hasIpv4 ? 2 : 0 ) + ( wireless ? 0 : 1 );
                if( score > bestScore )
                {
                    bestScore = score;
                    best = HexFormat.ofDelimiter( ":" ).withUpperCase( ).formatHex( address );
                }
            }
        }
        catch( final Exception e )
        {
            log.log( Level.FINE, "No MAC address", e );
        }
        return best;
    }
}
