package com.group_finity.mascot.notify;

import java.awt.Desktop;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

/**
 * Local HTTP API, so other programs (scripts, AI assistants) can make the mascot speak.
 *
 * <pre>
 * POST http://127.0.0.1:47321/notify
 * Authorization: Bearer &lt;contents of ~/.shimeji-notify/token&gt;
 * Content-Type: application/json
 *
 * {
 *   "title": "Claude",                      required
 *   "message": "Terminei a tarefa",         optional
 *   "source": "claude",                     optional, for the log
 *   "seconds": 15,                          optional, time on screen
 *   "link": "https://...",                  optional, opened when the bubble is clicked
 *   "focus": "Code.exe",                    optional, program brought to the front on click
 *   "unlessForeground": ["Code.exe"]        optional, skip if the user is already in one of these
 * }
 *
 * POST http://127.0.0.1:47321/command
 * Authorization: Bearer &lt;token&gt;
 * { "acao": "hora" }                          runs one of the assistant's actions
 *
 * POST http://127.0.0.1:47321/ask             a question with buttons; waits for the answer
 *
 * GET http://127.0.0.1:47321/health         no token needed
 * </pre>
 *
 * Only connections from this computer are accepted. Other computers reach this one
 * through the server (see com.group_finity.mascot.assistant.ServerLink).
 */
final class NotifyServer
{
    private static final Logger log = Logger.getLogger( NotifyServer.class.getName( ) );
    private static final int MAX_BODY = 64 * 1024;

    private final HttpServer server;
    private final byte[] token;
    private final NotificationCenter center;
    private final int defaultSeconds;

    NotifyServer( final int port, final String token, final NotificationCenter center, final int defaultSeconds ) throws IOException
    {
        this.token = token.getBytes( StandardCharsets.US_ASCII );
        this.center = center;
        this.defaultSeconds = defaultSeconds;
        this.server = HttpServer.create( new InetSocketAddress( InetAddress.getLoopbackAddress( ), port ), 0 );
        // Several threads: /ask waits for the user while other requests go on
        this.server.setExecutor( Executors.newFixedThreadPool( 16, r ->
        {
            final Thread thread = new Thread( r, "Shimeji notify API" );
            thread.setDaemon( true );
            return thread;
        } ) );
        this.server.createContext( "/health", guarded( this::health ) );
        this.server.createContext( "/notify", guarded( this::notify ) );
        this.server.createContext( "/command", guarded( this::command ) );
        this.server.createContext( "/ask", guarded( this::ask ) );
    }

    void start( )
    {
        server.start( );
        log.log( Level.INFO, "Notification API listening on {0}", server.getAddress( ) );
    }

    void stop( )
    {
        server.stop( 0 );
    }

    private void health( final HttpExchange exchange ) throws IOException
    {
        respond( exchange, 200, "{\"ok\":true}" );
    }

    private void notify( final HttpExchange exchange ) throws IOException
    {
        try
        {
            if( !"POST".equals( exchange.getRequestMethod( ) ) )
            {
                respond( exchange, 405, "{\"error\":\"use POST\"}" );
                return;
            }
            if( !authorized( exchange ) )
            {
                respond( exchange, 401, "{\"error\":\"missing or wrong token\"}" );
                return;
            }

            final JsonObject body;
            try( InputStream in = exchange.getRequestBody( ) )
            {
                final byte[] bytes = in.readNBytes( MAX_BODY + 1 );
                if( bytes.length > MAX_BODY )
                {
                    respond( exchange, 413, "{\"error\":\"body too large\"}" );
                    return;
                }
                body = JsonParser.parseString( new String( bytes, StandardCharsets.UTF_8 ) ).getAsJsonObject( );
            }
            catch( final RuntimeException e )
            {
                respond( exchange, 400, "{\"error\":\"body must be a JSON object\"}" );
                return;
            }

            final String title = string( body, "title" );
            if( title == null || title.isBlank( ) )
            {
                respond( exchange, 400, "{\"error\":\"title is required\"}" );
                return;
            }

            if( ForegroundApp.isAnyOf( strings( body, "unlessForeground" ) ) )
            {
                respond( exchange, 200, "{\"status\":\"skipped\",\"reason\":\"user is in that program\"}" );
                return;
            }

            final String link = string( body, "link" );
            final String focus = string( body, "focus" );
            final Runnable onClick = clickAction( link, focus );
            final int seconds = body.has( "seconds" ) ? body.get( "seconds" ).getAsInt( ) : defaultSeconds;
            final String source = string( body, "source" );

            center.post( new Notification( source == null ? "api" : source, title, string( body, "message" ), onClick, seconds,
                                              com.group_finity.mascot.assistant.Companion.gestureOf( source, string( body, "humor" ) ) ) );
            // "humor": "feliz" or "triste" makes the shimeji react (celebrate a build, mourn a failure)
            com.group_finity.mascot.assistant.Companion.react( string( body, "humor" ) );
            respond( exchange, 200, "{\"status\":\"shown\"}" );
        }
        catch( final RuntimeException e )
        {
            log.log( Level.WARNING, "Notification API request failed", e );
            respond( exchange, 500, "{\"error\":\"internal error\"}" );
        }
    }

    /**
     * The shimeji asks a question with buttons and the request waits for the answer.
     * { "question": "Posso rodar npm test?", "options": ["Sim","Não"], "seconds": 120,
     *   "unlessForeground": ["Code.exe"] }  ->  { "answer": 0 }  (-1 = no answer)
     */
    private void ask( final HttpExchange exchange ) throws IOException
    {
        try
        {
            if( !"POST".equals( exchange.getRequestMethod( ) ) )
            {
                respond( exchange, 405, "{\"error\":\"use POST\"}" );
                return;
            }
            if( !authorized( exchange ) )
            {
                respond( exchange, 401, "{\"error\":\"missing or wrong token\"}" );
                return;
            }
            final JsonObject body;
            try( InputStream in = exchange.getRequestBody( ) )
            {
                final byte[] bytes = in.readNBytes( MAX_BODY + 1 );
                body = JsonParser.parseString( new String( bytes, StandardCharsets.UTF_8 ) ).getAsJsonObject( );
            }
            catch( final RuntimeException e )
            {
                respond( exchange, 400, "{\"error\":\"body must be a JSON object\"}" );
                return;
            }
            final String question = string( body, "question" );
            if( question == null || question.isBlank( ) )
            {
                respond( exchange, 400, "{\"error\":\"question is required\"}" );
                return;
            }
            if( ForegroundApp.isAnyOf( strings( body, "unlessForeground" ) ) )
            {
                respond( exchange, 200, "{\"answer\":-1,\"reason\":\"user is in that program\"}" );
                return;
            }
            List<String> options = strings( body, "options" );
            if( options.isEmpty( ) )
            {
                options = List.of( "Sim", "Não" );
            }
            final int seconds = Math.max( 5, Math.min( 600, body.has( "seconds" ) ? body.get( "seconds" ).getAsInt( ) : 120 ) );
            final int answer = QuestionBubble.ask( question, options, seconds, strings( body, "cancelIfForeground" ) ).join( );
            respond( exchange, 200, "{\"answer\":" + answer + "}" );
        }
        catch( final RuntimeException e )
        {
            log.log( Level.WARNING, "Ask API request failed", e );
            respond( exchange, 500, "{\"error\":\"internal error\"}" );
        }
    }

    /** Only this computer: anything else is refused (the server is reached by the Shimeji itself). */
    private HttpHandler guarded( final HttpHandler handler )
    {
        return exchange ->
        {
            final InetAddress from = exchange.getRemoteAddress( ).getAddress( );
            if( from.isLoopbackAddress( ) )
            {
                handler.handle( exchange );
                return;
            }
            log.log( Level.WARNING, "Refused API request to {0} from {1}", new Object[ ] { exchange.getRequestURI( ).getPath( ), from } );
            respond( exchange, 403, "{\"error\":\"not allowed from this address\"}" );
        };
    }

    /** Runs one of the assistant's actions (see Assistant). */
    private void command( final HttpExchange exchange ) throws IOException
    {
        try
        {
            if( !"POST".equals( exchange.getRequestMethod( ) ) )
            {
                respond( exchange, 405, "{\"error\":\"use POST\"}" );
                return;
            }
            final JsonObject body;
            try( InputStream in = exchange.getRequestBody( ) )
            {
                final byte[] bytes = in.readNBytes( MAX_BODY + 1 );
                if( bytes.length > MAX_BODY )
                {
                    respond( exchange, 413, "{\"error\":\"body too large\"}" );
                    return;
                }
                body = JsonParser.parseString( new String( bytes, StandardCharsets.UTF_8 ) ).getAsJsonObject( );
            }
            catch( final RuntimeException e )
            {
                respond( exchange, 400, "{\"error\":\"body must be a JSON object\"}" );
                return;
            }

            if( !authorized( exchange ) )
            {
                respond( exchange, 401, "{\"ok\":false,\"resposta\":\"Token errado.\"}" );
                return;
            }

            final com.group_finity.mascot.assistant.Assistant.Result result =
                    com.group_finity.mascot.assistant.Assistant.runCommand( string( body, "acao" ), body );
            final JsonObject answer = new JsonObject( );
            answer.addProperty( "ok", result.status( ) == 200 );
            answer.addProperty( "resposta", result.reply( ) );
            respond( exchange, result.status( ), answer.toString( ) );
        }
        catch( final RuntimeException e )
        {
            log.log( Level.WARNING, "Command API request failed", e );
            respond( exchange, 500, "{\"ok\":false,\"resposta\":\"Erro interno.\"}" );
        }
    }

    private static Runnable clickAction( final String link, final String focus )
    {
        final URI uri = link == null ? null : URI.create( link );
        final boolean webLink = uri != null && ( "https".equalsIgnoreCase( uri.getScheme( ) ) || "http".equalsIgnoreCase( uri.getScheme( ) ) );
        if( !webLink && focus == null )
        {
            return null;
        }
        return ( ) ->
        {
            if( focus != null )
            {
                ForegroundApp.activate( focus );
            }
            if( webLink )
            {
                openInBrowser( uri );
            }
        };
    }

    static void openInBrowser( final URI uri )
    {
        try
        {
            Desktop.getDesktop( ).browse( uri );
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.WARNING, "Could not open " + uri, e );
        }
    }

    private boolean authorized( final HttpExchange exchange )
    {
        final String header = exchange.getRequestHeaders( ).getFirst( "Authorization" );
        if( header == null || !header.startsWith( "Bearer " ) )
        {
            return false;
        }
        return MessageDigest.isEqual( token, header.substring( 7 ).strip( ).getBytes( StandardCharsets.US_ASCII ) );
    }

    private static String string( final JsonObject body, final String key )
    {
        final JsonElement value = body.get( key );
        return value == null || value.isJsonNull( ) ? null : value.getAsString( );
    }

    private static List<String> strings( final JsonObject body, final String key )
    {
        final List<String> list = new ArrayList<>( );
        final JsonElement value = body.get( key );
        if( value == null || value.isJsonNull( ) )
        {
            return list;
        }
        if( value.isJsonArray( ) )
        {
            final JsonArray array = value.getAsJsonArray( );
            array.forEach( item -> list.add( item.getAsString( ) ) );
        }
        else
        {
            list.add( value.getAsString( ) );
        }
        return list;
    }

    private static void respond( final HttpExchange exchange, final int status, final String json ) throws IOException
    {
        final byte[] bytes = json.getBytes( StandardCharsets.UTF_8 );
        exchange.getResponseHeaders( ).set( "Content-Type", "application/json; charset=utf-8" );
        exchange.sendResponseHeaders( status, bytes.length );
        try( OutputStream out = exchange.getResponseBody( ) )
        {
            out.write( bytes );
        }
    }
}
