package com.group_finity.mascot.assistant;

import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The connection to your server's Aizen hub (integrations/hub, in Coolify). This computer
 * connects to it by itself, only outgoing over HTTPS, like a browser: there is nothing to
 * install or open. Through the hub the Aizens of your computers talk to each other, a
 * computer that is off can be woken up (the hub learns this computer's MAC address from
 * here), and the hub's notices (builds) arrive.
 *
 * Commands come through a WebSocket that stays open (/ws/aizen): the server sends each command
 * the moment it exists, instead of this computer asking every few seconds. Each one is run and
 * answered with POST /reply. A server from before that has only the long polling of GET /poll.
 */
final class ServerLink
{
    private static final Logger log = Logger.getLogger( ServerLink.class.getName( ) );

    /** How this program introduces itself to the server (instead of Java's default name). */
    static final String AGENT = "Aizen/" + Updater.currentBuild( ) + " (Windows)";

    /** A request to the server, with this program's name. */
    static HttpRequest.Builder request( final URI uri )
    {
        return HttpRequest.newBuilder( uri ).header( "User-Agent", AGENT );
    }

    /** Biggest piece of a file in one request: behind Cloudflare a request may not pass 100 MB. */
    private static final long PIECE = 64L * 1024 * 1024;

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

        /**
         * The server now gives another key for this computer than the one kept here: a reinstall, or
         * somebody in the middle. Nothing goes to it encrypted until the user trusts the new key.
         */
        void keyChanged( String computer, String key );

        /** The server has a new address, and this computer's key already works there: use it from now on. */
        default void moved( String address, String token )
        {
        }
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

    /** This computer's identity and the keys of the others (end-to-end encryption). */
    private final E2E e2e;
    /** Keys already asked about in this run. */
    private final java.util.Set<String> asked = java.util.concurrent.ConcurrentHashMap.newKeySet( );
    /** Sealed requests already run (each has a number of its own): one sent again is refused. */
    private final java.util.Map<String, Long> seen = new java.util.concurrent.ConcurrentHashMap<>( );
    private static final long FRESH_MILLIS = 10 * 60_000;

    ServerLink( final String url, final String token, final String name, final E2E e2e, final Handler handler )
    {
        this.e2e = e2e;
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
        long backoff = 5_000;
        boolean socketWorks = true;
        while( running )
        {
            try
            {
                if( socketWorks )
                {
                    final long opened = System.currentTimeMillis( );
                    final int refused = runSocket( mac );
                    if( refused == 0 )
                    {
                        // It was open and closed (the server restarted, the internet blinked): again soon,
                        // later and later if it keeps closing at once
                        backoff = System.currentTimeMillis( ) - opened > 60_000 ? 5_000 : Math.min( 60_000, backoff * 2 );
                        Thread.sleep( 1_000 + ( backoff - 5_000 ) );
                        continue;
                    }
                    if( refused != 401 && refused != 403 )
                    {
                        // A server from before the WebSocket (404), or something on the way that does not pass it
                        log.log( Level.INFO, "The server did not open the WebSocket ({0}): asking it from time to time", refused );
                        socketWorks = false;
                    }
                }
                // Also says why a WebSocket was refused: removed, deactivated, or waiting for approval
                askOnce( mac );
                backoff = 5_000;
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

    private boolean connected;
    /** What the server said when it closed the WebSocket ("Este Aizen foi removido..."). */
    private volatile String farewell;

    /** The server answered: this computer is in, and maybe was just approved. */
    private void inNow( final String how )
    {
        deactivated = false;
        if( !connected )
        {
            log.log( Level.INFO, "Connected to the server {0} as \"{1}\" ({2})", new Object[ ] { url, name, how } );
            connected = true;
        }
        if( waiting )
        {
            waiting = false;
            handler.approved( );
        }
    }

    /**
     * The open channel: lasts until it closes. A ping comes from the server every 20 seconds; with
     * none for 75, the connection is taken for dead.
     *
     * @return 0 when it was open and then ended, or the status with which the server refused it
     */
    private int runSocket( final String mac ) throws java.io.IOException, InterruptedException
    {
        final CompletableFuture<Integer> ended = new CompletableFuture<>( );
        final AtomicLong heard = new AtomicLong( System.currentTimeMillis( ) );
        final WebSocket.Listener listener = new WebSocket.Listener( )
        {
            private final StringBuilder text = new StringBuilder( );

            @Override
            public CompletionStage<?> onText( final WebSocket socket, final CharSequence data, final boolean last )
            {
                heard.set( System.currentTimeMillis( ) );
                text.append( data );
                if( last )
                {
                    final String message = text.toString( );
                    text.setLength( 0 );
                    try
                    {
                        final JsonObject json = JsonParser.parseString( message ).getAsJsonObject( );
                        if( json.has( "fim" ) )
                        {
                            // Deactivated, removed or joined elsewhere: GET /poll tells which, as always
                            farewell = message( message, null );
                            ended.complete( json.has( "status" ) ? json.get( "status" ).getAsInt( ) : 401 );
                        }
                        else
                        {
                            handle( json );
                        }
                    }
                    catch( final RuntimeException e )
                    {
                        log.log( Level.WARNING, "Bad message from the server", e );
                    }
                }
                socket.request( 1 );
                return null;
            }

            @Override
            public CompletionStage<?> onPing( final WebSocket socket, final ByteBuffer message )
            {
                heard.set( System.currentTimeMillis( ) ); // the answer (pong) is sent by Java itself
                socket.request( 1 );
                return null;
            }

            @Override
            public CompletionStage<?> onClose( final WebSocket socket, final int status, final String reason )
            {
                ended.complete( 0 );
                return null;
            }

            @Override
            public void onError( final WebSocket socket, final Throwable error )
            {
                ended.complete( 0 );
            }
        };
        final WebSocket.Builder builder = http.newWebSocketBuilder( ).connectTimeout( Duration.ofSeconds( 10 ) )
                .header( "Authorization", "Bearer " + token ).header( "User-Agent", AGENT )
                .header( "X-Aizen-Versao", Updater.currentBuild( ) ).header( "X-Aizen-Chave", e2e.publicKey( ) );
        if( !mac.isEmpty( ) )
        {
            builder.header( "X-Aizen-Mac", mac );
        }
        final WebSocket socket;
        try
        {
            socket = builder.buildAsync( URI.create( url.replaceFirst( "^http", "ws" ) + "/ws/aizen" ), listener ).get( 20, TimeUnit.SECONDS );
        }
        catch( final ExecutionException e )
        {
            if( e.getCause( ) instanceof WebSocketHandshakeException refused )
            {
                return refused.getResponse( ).statusCode( );
            }
            throw new java.io.IOException( e.getCause( ) );
        }
        catch( final TimeoutException e )
        {
            throw new java.io.IOException( "The WebSocket did not open in time" );
        }
        inNow( "WebSocket" );
        try
        {
            while( true )
            {
                try
                {
                    return ended.get( 15, TimeUnit.SECONDS );
                }
                catch( final TimeoutException e )
                {
                    if( System.currentTimeMillis( ) - heard.get( ) > 75_000 )
                    {
                        log.warning( "Nothing from the server for 75 seconds: connecting again" );
                        connected = false;
                        return 0;
                    }
                }
                catch( final ExecutionException e )
                {
                    return 0;
                }
            }
        }
        finally
        {
            socket.abort( );
        }
    }

    /** One long-polling request (GET /poll): waits up to 25 seconds for commands. */
    private void askOnce( final String mac ) throws java.io.IOException, InterruptedException
    {
        final HttpRequest.Builder ask = request( URI.create( url + "/poll" ) )
                .timeout( Duration.ofSeconds( 45 ) )
                .header( "Authorization", "Bearer " + token )
                .header( "X-Aizen-Versao", Updater.currentBuild( ) ).header( "X-Aizen-Chave", e2e.publicKey( ) );
        if( !mac.isEmpty( ) )
        {
            ask.header( "X-Aizen-Mac", mac );
        }
        final HttpResponse<String> response = http.send( ask.GET( ).build( ), HttpResponse.BodyHandlers.ofString( StandardCharsets.UTF_8 ) );
        if( response.statusCode( ) == 401 )
        {
            log.warning( "This Aizen was removed from the server" );
            running = false;
            handler.lostAccess( true, farewell != null ? farewell : message( response.body( ), "Este Aizen foi removido do servidor." ) );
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
            return;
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
            return;
        }
        if( response.statusCode( ) != 200 )
        {
            throw new java.io.IOException( "HTTP " + response.statusCode( ) );
        }
        inNow( "long polling" );
        handle( JsonParser.parseString( response.body( ) ).getAsJsonObject( ) );
    }

    /**
     * The server says it has another address (through Cloudflare, say). It is used only after this
     * computer's own key works there, so the address can only lead to this same server.
     */
    private void checkAddress( final String address )
    {
        final URI uri;
        try
        {
            uri = URI.create( address );
        }
        catch( final IllegalArgumentException e )
        {
            return;
        }
        if( !"https".equals( uri.getScheme( ) ) || uri.getHost( ) == null || address.equalsIgnoreCase( url ) || !asked.add( "endereco " + address ) )
        {
            return;
        }
        final Thread check = new Thread( ( ) ->
        {
            // A new name may take a while to be known here (the router keeps "it does not exist" for some
            // minutes): tried again every 10 minutes for a day, whether the server says something or not
            for( int attempt = 0; attempt < 144 && running; attempt++ )
            {
                try
                {
                    final HttpResponse<String> response = client( address ).send(
                            request( URI.create( address + "/computadores" ) ).timeout( Duration.ofSeconds( 20 ) )
                                    .header( "Authorization", "Bearer " + token ).GET( ).build( ),
                            HttpResponse.BodyHandlers.ofString( ) );
                    if( response.statusCode( ) == 200 && JsonParser.parseString( response.body( ) ).getAsJsonObject( ).get( "ok" ).getAsBoolean( ) )
                    {
                        if( running )
                        {
                            log.log( Level.INFO, "The server moved to {0}", address );
                            handler.moved( address, token );
                        }
                        return;
                    }
                    log.log( Level.INFO, "The new address {0} did not take this computer''s key ({1}): staying", new Object[ ] { address, response.statusCode( ) } );
                    if( response.statusCode( ) == 401 || response.statusCode( ) == 403 )
                    {
                        return; // another server: never
                    }
                }
                catch( final Exception e )
                {
                    log.log( Level.INFO, "The new address {0} did not answer: staying ({1})", new Object[ ] { address, e.toString( ) } );
                }
                try
                {
                    Thread.sleep( 10 * 60_000 );
                }
                catch( final InterruptedException e )
                {
                    return;
                }
            }
        }, "Shimeji server address" );
        check.setDaemon( true );
        check.start( );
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
        final JsonElement address = answer.get( "endereco" );
        if( address != null && address.isJsonPrimitive( ) )
        {
            checkAddress( address.getAsString( ).strip( ).replaceAll( "/+$", "" ) );
        }
        final JsonElement keys = answer.get( "chaves" );
        if( keys != null && keys.isJsonObject( ) )
        {
            for( final var entry : keys.getAsJsonObject( ).entrySet( ) )
            {
                final String other = entry.getKey( );
                final String key = entry.getValue( ).isJsonPrimitive( ) ? entry.getValue( ).getAsString( ) : "";
                if( other.equalsIgnoreCase( name ) && E2E.isKey( key ) && !key.equals( e2e.publicKey( ) ) && asked.add( "eu " + key ) )
                {
                    // The server keeps the key of the login: this one is new (another Windows account?)
                    log.log( Level.WARNING, "The server has another key for this computer ({0}): the others cannot seal for it until it joins again",
                             E2E.fingerprint( key ) );
                }
                if( other.equalsIgnoreCase( name ) || !E2E.isKey( key ) )
                {
                    continue;
                }
                final String kept = e2e.known( other );
                if( kept == null )
                {
                    e2e.trust( other, key ); // the first one seen of this computer
                    log.log( Level.INFO, "Key of {0}: {1}", new Object[ ] { other, E2E.fingerprint( key ) } );
                }
                else if( !kept.equals( key ) && asked.add( other + " " + key ) )
                {
                    log.log( Level.WARNING, "The server gives another key for {0}: {1} (kept: {2})",
                             new Object[ ] { other, E2E.fingerprint( key ), E2E.fingerprint( kept ) } );
                    handler.keyChanged( other, key );
                }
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
        final String from = string( command, "de" );
        String action = string( command, "acao" );
        String text = string( command, "texto" );
        final boolean sealed = "e2e".equals( action );
        String reply = null;
        String number = null; // of the sealed request: its answer is sealed for it alone
        if( sealed )
        {
            try
            {
                // Only the computer "de" seals with its key: whoever else wrote it, it does not open
                final JsonObject inside = JsonParser.parseString( e2e.open( from, text == null ? "" : text, "pedido" ) ).getAsJsonObject( );
                final long age = Math.abs( System.currentTimeMillis( ) - inside.get( "t" ).getAsLong( ) );
                final String n = inside.get( "n" ).getAsString( );
                seen.values( ).removeIf( time -> System.currentTimeMillis( ) - time > 2 * FRESH_MILLIS );
                if( !from.equals( string( inside, "de" ) ) || age > FRESH_MILLIS || seen.putIfAbsent( n, System.currentTimeMillis( ) ) != null )
                {
                    throw new java.security.GeneralSecurityException( "Old, repeated or misaddressed request" );
                }
                number = n;
                action = string( inside, "acao" );
                text = string( inside, "texto" );
            }
            catch( final java.security.GeneralSecurityException | RuntimeException e )
            {
                log.log( Level.WARNING, "A sealed request from {0} did not open: {1}", new Object[ ] { from, e.toString( ) } );
                reply = "Não confiei no pedido cifrado que veio de " + from + " (velho, repetido, mexido no caminho ou com outra chave).";
                action = null;
            }
        }
        if( action != null )
        {
            try
            {
                reply = handler.run( action, new AssistantAction.Args( text, from, string( command, "titulo" ), string( command, "humor" ) ) );
            }
            catch( final RuntimeException e )
            {
                log.log( Level.WARNING, "Command from the server failed", e );
                reply = "Deu erro ao fazer isso.";
            }
        }
        // A refusal goes in the open: it carries nothing, and it is not taken for an answer
        if( number != null && reply != null )
        {
            try
            {
                reply = e2e.seal( from, reply, "resposta " + number );
            }
            catch( final java.security.GeneralSecurityException e )
            {
                reply = "Deu erro ao cifrar a resposta.";
            }
        }
        final JsonObject body = new JsonObject( );
        body.addProperty( "id", string( command, "id" ) );
        body.addProperty( "resposta", reply );
        post( "/reply", body, 10 );
    }

    E2E e2e( )
    {
        return e2e;
    }

    // ---------------------------------------------------------------- asking

    /** Asks another computer to run an action; blocks until it answers (some seconds). */
    String send( final String to, final String action, final String text )
    {
        final JsonObject body = new JsonObject( );
        body.addProperty( "para", to );
        body.addProperty( "de", name );
        if( e2e.known( to ) == null )
        {
            // A computer whose Aizen is from before the encryption: as before, only inside HTTPS
            body.addProperty( "acao", action );
            if( text != null )
            {
                body.addProperty( "texto", text );
            }
            return post( "/send", body, 20 );
        }
        // The server sees only who sends to whom: what is asked, and the answer, only the two computers read
        final JsonObject inside = new JsonObject( );
        inside.addProperty( "acao", action );
        inside.addProperty( "texto", text );
        inside.addProperty( "de", name );
        inside.addProperty( "t", System.currentTimeMillis( ) );
        final String number = java.util.UUID.randomUUID( ).toString( );
        inside.addProperty( "n", number );
        try
        {
            body.addProperty( "acao", "e2e" );
            body.addProperty( "texto", e2e.seal( to, inside.toString( ), "pedido" ) );
        }
        catch( final java.security.GeneralSecurityException e )
        {
            log.log( Level.WARNING, "Could not seal the request", e );
            return "Não consegui cifrar o pedido para " + to + ".";
        }
        final String reply = post( "/send", body, 20 );
        if( !reply.startsWith( E2E.SEALED ) )
        {
            return reply; // said by the server itself ("não está conectado"...)
        }
        try
        {
            return e2e.open( to, reply, "resposta " + number ); // the answer of this request, not of another
        }
        catch( final java.security.GeneralSecurityException e )
        {
            log.log( Level.WARNING, "The answer of " + to + " did not open", e );
            return "A resposta de " + to + " não veio com a chave que eu conheço. Não confiei nela.";
        }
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
                request( URI.create( url + "/versao/arquivo" ) ).timeout( Duration.ofMinutes( 15 ) )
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

    /**
     * Sends the file in pieces of up to 64 MB: the first one says the whole size, the others go to
     * /arquivo/<id>/mais. @return the server's answer to the last piece (or to the one that failed)
     */
    private HttpResponse<String> upload( final java.nio.file.Path file, final String to, final String use, final SendProgress progress ) throws java.io.IOException
    {
        if( e2e.known( to ) == null )
        {
            return upload( file, file.getFileName( ).toString( ), null, to, use, progress ); // the panel, or an Aizen from before
        }
        // Encrypted here with a key of its own, which goes sealed for that computer with the name:
        // the server keeps only "arquivo.aizen" and its size
        final java.nio.file.Path sealed = java.nio.file.Files.createTempFile( "aizen-envio", ".aizen" );
        try
        {
            final byte[ ] key = E2E.newKey( );
            E2E.sealFile( file, sealed, key );
            final JsonObject about = new JsonObject( );
            about.addProperty( "nome", file.getFileName( ).toString( ) );
            about.addProperty( "chave", java.util.Base64.getEncoder( ).encodeToString( key ) );
            about.addProperty( "tamanho", java.nio.file.Files.size( file ) );
            return upload( sealed, "arquivo.aizen", e2e.seal( to, about.toString( ), "arquivo" ), to, use, progress );
        }
        catch( final java.security.GeneralSecurityException e )
        {
            throw new java.io.IOException( "Could not encrypt the file", e );
        }
        finally
        {
            java.nio.file.Files.deleteIfExists( sealed );
        }
    }

    /** @param about the real name and key, sealed for the other computer; null when the file goes as it is */
    private HttpResponse<String> upload( final java.nio.file.Path file, final String fileName, final String about, final String to, final String use,
                                         final SendProgress progress ) throws java.io.IOException
    {
        final long size = java.nio.file.Files.size( file );
        String route = "/arquivo?para=" + encode( to ) + "&nome=" + encode( fileName ) + use + "&total=" + size;
        try( java.nio.channels.FileChannel channel = java.nio.channels.FileChannel.open( file ) )
        {
            for( long from = 0; ; )
            {
                final long length = Math.min( PIECE, size - from );
                final long start = from;
                final java.io.InputStream piece = new java.io.InputStream( )
                {
                    private final java.io.InputStream in = java.nio.channels.Channels.newInputStream( channel.position( start ) );
                    private long sent;

                    @Override
                    public int read( ) throws java.io.IOException
                    {
                        final byte[ ] one = new byte[ 1 ];
                        return read( one, 0, 1 ) < 0 ? -1 : one[ 0 ] & 0xff;
                    }

                    @Override
                    public int read( final byte[ ] buffer, final int offset, final int count ) throws java.io.IOException
                    {
                        if( sent >= length )
                        {
                            return -1;
                        }
                        final int read = in.read( buffer, offset, ( int ) Math.min( count, length - sent ) );
                        sent += Math.max( 0, read );
                        progress.sent( Math.min( start + sent, size ), size );
                        return read;
                    }
                };
                final HttpRequest.Builder sending = request( URI.create( url + route ) ).timeout( Duration.ofHours( 1 ) ).header( "Authorization", "Bearer " + token )
                        .header( "Content-Type", "application/octet-stream" );
                if( about != null && start == 0 )
                {
                    sending.header( "X-Aizen-Cifra", about );
                }
                final HttpResponse<String> response = http.send(
                        sending.POST( HttpRequest.BodyPublishers.fromPublisher( HttpRequest.BodyPublishers.ofInputStream( ( ) -> piece ), length ) ).build( ),
                        HttpResponse.BodyHandlers.ofString( StandardCharsets.UTF_8 ) );
                final JsonObject answer;
                try
                {
                    answer = JsonParser.parseString( response.body( ) ).getAsJsonObject( );
                }
                catch( final RuntimeException e )
                {
                    return response;
                }
                if( response.statusCode( ) != 200 || !answer.has( "continua" ) || !answer.get( "continua" ).getAsBoolean( ) )
                {
                    return response;
                }
                from += length;
                route = "/arquivo/" + encode( answer.get( "id" ).getAsString( ) ) + "/mais";
            }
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
                request( URI.create( url + "/arquivo/" + id ) ).timeout( Duration.ofHours( 1 ) )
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
        return isConfigured( ) ? call( request( URI.create( url + path ) ).GET( ), 15 )
                               : "Não estou ligado ao servidor. Clique em mim com o botão direito > Conectar ao servidor.";
    }

    private String post( final String path, final JsonObject body, final int seconds )
    {
        return call( request( URI.create( url + path ) )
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
        final HttpClient http = client( url );
        final JsonObject body = new JsonObject( );
        body.addProperty( "nome", name );
        body.addProperty( "etapas", true );
        if( code != null )
        {
            body.addProperty( code.isEmpty( ) ? "aprovar" : "codigo", code.isEmpty( ) ? "sim" : code );
        }
        try
        {
            // The password never goes: only the proof that this computer knows it, for this challenge
            final JsonObject challenge = challenge( http, base );
            if( challenge == null )
            {
                // Never the password itself: whoever pretends to be an old server would get it
                return Login.failed( "O servidor é de uma versão antiga, que pede a senha aberta. Atualize o hub no servidor e tente de novo." );
            }
            final byte[ ] key = passwordKey( password, challenge );
            body.addProperty( "desafio", challenge.get( "desafio" ).getAsString( ) );
            body.addProperty( "prova", HexFormat.of( ).formatHex( hmac( key, "aizen-login", challenge.get( "desafio" ).getAsString( ), name ) ) );
            final HttpResponse<String> response = http.send( request( URI.create( base + "/login" ) )
                    .timeout( Duration.ofSeconds( 30 ) )
                    .header( "Content-Type", "application/json; charset=utf-8" )
                    .POST( HttpRequest.BodyPublishers.ofString( body.toString( ), StandardCharsets.UTF_8 ) ).build( ),
                    HttpResponse.BodyHandlers.ofString( StandardCharsets.UTF_8 ) );
            final JsonObject json = JsonParser.parseString( response.body( ) ).getAsJsonObject( );
            if( response.statusCode( ) == 200 && json.has( "cifrado" ) )
            {
                final String token = openToken( json.get( "cifrado" ).getAsString( ), hmac( key, "aizen-token", challenge.get( "desafio" ).getAsString( ) ) );
                return new Login( token, null, false, json.has( "aguardando" ) );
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

    /** A one-time challenge of the server; null when the server is from before it. */
    private static JsonObject challenge( final HttpClient http, final String base ) throws java.io.IOException, InterruptedException
    {
        final HttpResponse<String> response = http.send( request( URI.create( base + "/login/desafio" ) ).timeout( Duration.ofSeconds( 20 ) ).GET( ).build( ),
                                                          HttpResponse.BodyHandlers.ofString( StandardCharsets.UTF_8 ) );
        if( response.statusCode( ) == 404 )
        {
            return null;
        }
        final JsonObject json = JsonParser.parseString( response.body( ) ).getAsJsonObject( );
        if( !json.has( "desafio" ) || !json.get( "desafio" ).getAsString( ).matches( "[0-9a-f]{64}" ) )
        {
            throw new java.io.IOException( "Bad challenge from the server" );
        }
        return json;
    }

    /** PBKDF2 of the password with the server's salt: the same key the server keeps. */
    private static byte[ ] passwordKey( final String password, final JsonObject challenge ) throws java.security.GeneralSecurityException
    {
        final int rounds = challenge.get( "voltas" ).getAsInt( );
        if( rounds < 100_000 || rounds > 5_000_000 )
        {
            throw new java.security.GeneralSecurityException( "Odd number of rounds: " + rounds );
        }
        final PBEKeySpec spec = new PBEKeySpec( password.toCharArray( ), HexFormat.of( ).parseHex( challenge.get( "sal" ).getAsString( ) ), rounds, 256 );
        try
        {
            return SecretKeyFactory.getInstance( "PBKDF2WithHmacSHA256" ).generateSecret( spec ).getEncoded( );
        }
        finally
        {
            spec.clearPassword( );
        }
    }

    private static byte[ ] hmac( final byte[ ] key, final String... parts ) throws java.security.GeneralSecurityException
    {
        final Mac mac = Mac.getInstance( "HmacSHA256" );
        mac.init( new SecretKeySpec( key, "HmacSHA256" ) );
        return mac.doFinal( String.join( "|", parts ).getBytes( StandardCharsets.UTF_8 ) );
    }

    /** The key of this computer, sent encrypted (AES-256-GCM: iv, text, tag). */
    private static String openToken( final String sealed, final byte[ ] key ) throws java.security.GeneralSecurityException
    {
        final byte[ ] bytes = java.util.Base64.getDecoder( ).decode( sealed );
        final Cipher cipher = Cipher.getInstance( "AES/GCM/NoPadding" );
        cipher.init( Cipher.DECRYPT_MODE, new SecretKeySpec( key, "AES" ), new GCMParameterSpec( 128, bytes, 0, 12 ) );
        return new String( cipher.doFinal( bytes, 12, bytes.length - 12 ), StandardCharsets.UTF_8 );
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
