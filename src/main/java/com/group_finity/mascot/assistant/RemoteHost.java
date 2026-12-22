package com.group_finity.mascot.assistant;

import java.awt.Point;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.DirectColorModel;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * This computer being seen and controlled from the page /tela of your server: one WebSocket,
 * open only while somebody is looking. Only the pieces of the screen that changed are sent,
 * first quickly and then, when the picture stops, again with more quality. A new picture waits
 * for the previous ones to be shown on the other side, so nothing piles up on the way.
 *
 * It only starts when "Deixar acessar este computador" is on (remoto.permitir=true).
 */
final class RemoteHost
{
    private static final Logger log = Logger.getLogger( RemoteHost.class.getName( ) );

    private static final int TILE = 64;
    private static final int MAX_PIECE_HEIGHT = 256;
    private static final int MAX_WAITING = 3;
    private static final long FRAME_NANOS = TimeUnit.MILLISECONDS.toNanos( 16 );
    /** Files copied here go to the other side by themselves up to this size; bigger ones have to be asked for. */
    private static final long BY_ITSELF_BYTES = 100_000_000L;
    private static final long PASTE_BY_ITSELF_NANOS = TimeUnit.SECONDS.toNanos( 15 );
    private static final float FINE = 0.93f;
    /** Answers slower than this for 3 seconds make the picture smaller; faster than the other for 10 seconds, big again. */
    private static final long SLOW_MILLIS = 300;
    private static final long QUICK_MILLIS = 150;

    private static final Set<RemoteHost> OPEN = ConcurrentHashMap.newKeySet( );
    private static final HttpClient HTTP = HttpClient.newBuilder( ).connectTimeout( Duration.ofSeconds( 10 ) ).build( );
    private static final ExecutorService ENCODERS = Executors.newFixedThreadPool(
            Math.max( 2, Math.min( 6, Runtime.getRuntime( ).availableProcessors( ) / 2 ) ), daemon( "Shimeji remote pictures" ) );
    private static final ThreadLocal<ImageWriter> WRITER = ThreadLocal.withInitial( ( ) -> ImageIO.getImageWritersByFormatName( "jpeg" ).next( ) );

    private record Piece( int x, int y, int width, int height )
    {
    }

    /** The clipboard is read and written apart: another program may be holding it. */
    private static final ExecutorService CLIPBOARD = Executors.newSingleThreadExecutor( daemon( "Shimeji remote clipboard" ) );
    private final ServerLink link;
    /** Who sees this computer: where files copied here go to. */
    private final String by;
    private final Object clipboardLock = new Object( );
    private int knownClipboard = SharedClipboard.sequence( );
    private final AtomicInteger clipboardChange = new AtomicInteger( );
    private volatile long mayCopyUntil = System.nanoTime( );
    private volatile long askedUntil = System.nanoTime( );
    private final Runnable ended;
    private final RemoteInput input = new RemoteInput( );
    /** Messages leave one at a time: a WebSocket takes the next only after the previous. */
    private final ExecutorService sender = Executors.newSingleThreadExecutor( daemon( "Shimeji remote sender" ) );
    private final ExecutorService actions = Executors.newSingleThreadExecutor( daemon( "Shimeji remote input" ) );
    private final Object wake = new Object( );
    private final Map<Integer, Long> waiting = new ConcurrentHashMap<>( );

    private volatile WebSocket socket;
    /**
     * The encryption of this session, agreed with whoever sees it (each time the page connects):
     * everything between the two goes sealed, the server only passes it along. Null until agreed.
     */
    private volatile E2E.Session crypto;
    private volatile boolean open = true;
    private volatile boolean watched;
    /** The server says something every 20 seconds: silence for longer means the connection died without a word. */
    private volatile long lastHeard = System.nanoTime( );
    private static final long SILENCE_NANOS = TimeUnit.SECONDS.toNanos( 70 );
    private volatile boolean whole = true;
    private volatile int wantedMonitor;
    private volatile String quality = "auto";
    private volatile ScreenGrabber.Monitor monitor;
    private volatile long answerMillis = 80;
    /** Something was done from the other side: look at the screen right away. */
    private boolean hurry;

    // What the person here lets the other side do (asked in the Aizen's balloon, or said to it)
    private volatile boolean mayControl = true;
    private volatile boolean mayUseFiles = true;
    private volatile boolean mayUseClipboard = true;
    /** Asked by the other side: when it leaves, this computer is locked. */
    private volatile boolean lockWhenLeaving;
    /** The black screen here and this mouse and keyboard blocked: Esc three times here ends both. */
    private final RemoteGuard guard = new RemoteGuard( ( ) ->
    {
        sendGuard( );
        tell( "Alguém aí apertou Esc três vezes: a tela de lá voltou e o mouse e o teclado de lá foram liberados." );
    } );

    private RemoteHost( final ServerLink link, final String by, final Runnable ended )
    {
        this.link = link;
        this.by = by;
        this.ended = ended;
    }

    static boolean isBeingSeen( )
    {
        return !OPEN.isEmpty( );
    }

    static void closeAll( )
    {
        OPEN.forEach( host -> host.close( true ) );
    }

    /** Who sees this computer now, and what they may do: for the Aizen to say. Empty when nobody. */
    static String describe( )
    {
        final StringBuilder text = new StringBuilder( );
        for( final RemoteHost host : OPEN )
        {
            text.append( text.length( ) == 0 ? "" : " " ).append( who( host.by ) ).append( host.watched ? " está vendo esta tela" : " está conectado" )
                .append( host.mayControl ? " e pode mexer" : ", só vendo" ).append( host.mayUseFiles ? "" : ", sem os arquivos" )
                .append( host.guard.isDark( ) ? ", com a tela preta aqui" : "" ).append( host.guard.isBlocking( ) ? ", com este mouse e teclado bloqueados" : "" )
                .append( '.' );
        }
        return text.toString( );
    }

    static String who( final String by )
    {
        return "painel".equals( by ) ? "O painel do servidor" : "O computador \"" + by + "\"";
    }

    /** Lets whoever sees this computer use its mouse and keyboard, or only look. @return whether somebody sees it */
    static boolean allowControl( final boolean allowed )
    {
        OPEN.forEach( host -> host.permit( allowed, host.mayUseFiles, host.mayUseClipboard ) );
        return !OPEN.isEmpty( );
    }

    /** Lets whoever sees this computer take and put files in its folders. @return whether somebody sees it */
    static boolean allowFiles( final boolean allowed )
    {
        OPEN.forEach( host -> host.permit( host.mayControl, allowed, host.mayUseClipboard ) );
        return !OPEN.isEmpty( );
    }

    private void permit( final boolean control, final boolean files, final boolean clipboard )
    {
        mayControl = control;
        mayUseFiles = files;
        mayUseClipboard = clipboard;
        if( !control )
        {
            run( "{\"t\":\"solta\"}" ); // what is held down there is let go of here
            guard.end( ); // the black screen and the block are of whoever controls
            sendGuard( );
        }
        sendPermissions( );
    }

    private void sendPermissions( )
    {
        final JsonObject state = message( "permissoes" );
        state.addProperty( "controle", mayControl );
        state.addProperty( "arquivos", mayControl && mayUseFiles );
        state.addProperty( "area", mayUseClipboard );
        send( state );
    }

    private void sendGuard( )
    {
        final JsonObject state = message( "protecao" );
        state.addProperty( "preta", guard.isDark( ) );
        state.addProperty( "bloqueio", guard.isBlocking( ) );
        state.addProperty( "travarsair", lockWhenLeaving );
        send( state );
    }

    /**
     * Connects to the server for a session somebody asked for. Blocks until connected.
     *
     * @param ended called once when it is over
     */
    static void open( final ServerLink link, final String by, final String url, final String token, final String session, final Runnable ended ) throws IOException
    {
        final RemoteHost host = new RemoteHost( link, by, ended );
        OPEN.add( host ); // already now: switching the access off while it connects also stops it
        try
        {
            HTTP.newWebSocketBuilder( ).connectTimeout( Duration.ofSeconds( 10 ) ).header( "User-Agent", ServerLink.AGENT )
                .header( "Authorization", "Bearer " + token ).header( "X-Sessao", session )
                .buildAsync( URI.create( url.replaceFirst( "^http", "ws" ) + "/ws/host" ), host.new Listener( ) )
                .get( 12, TimeUnit.SECONDS );
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
            throw new IOException( e );
        }
        catch( final Exception e )
        {
            host.close( );
            throw new IOException( "Could not open the remote session", e );
        }
        if( !host.open )
        {
            final WebSocket late = host.socket;
            if( late != null )
            {
                late.abort( );
            }
            throw new IOException( "The remote session was closed while it opened" );
        }
        final Thread screen = new Thread( host::screenLoop, "Shimeji remote screen" );
        screen.setDaemon( true );
        screen.start( );
    }

    private void close( )
    {
        close( false );
    }

    /** @param here ended by the person at this computer: then it is not locked */
    private void close( final boolean here )
    {
        synchronized( this )
        {
            if( !open )
            {
                return;
            }
            open = false;
        }
        OPEN.remove( this );
        wakeUp( );
        input.releaseAll( );
        guard.end( );
        if( lockWhenLeaving && !here )
        {
            RemoteInput.Win.INSTANCE.LockWorkStation( );
        }
        final WebSocket current = socket;
        if( current != null )
        {
            current.abort( );
        }
        sender.shutdownNow( );
        actions.shutdownNow( );
        if( current != null )
        {
            ended.run( );
        }
    }

    // ---------------------------------------------------------------- what arrives

    private final class Listener implements WebSocket.Listener
    {
        private final StringBuilder text = new StringBuilder( );

        @Override
        public void onOpen( final WebSocket from )
        {
            socket = from; // before the first message, which is answered at once
            from.request( 1 );
        }

        @Override
        public CompletionStage<?> onPing( final WebSocket from, final ByteBuffer message )
        {
            lastHeard = System.nanoTime( ); // answered by Java itself
            from.request( 1 );
            return null;
        }

        @Override
        public CompletionStage<?> onText( final WebSocket from, final CharSequence data, final boolean last )
        {
            lastHeard = System.nanoTime( );
            text.append( data );
            if( last )
            {
                final String message = text.toString( );
                text.setLength( 0 );
                plain( message );
            }
            from.request( 1 );
            return null;
        }

        private final java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream( );

        @Override
        public CompletionStage<?> onBinary( final WebSocket from, final ByteBuffer data, final boolean last )
        {
            lastHeard = System.nanoTime( );
            final byte[ ] part = new byte[ data.remaining( ) ];
            data.get( part );
            bytes.write( part, 0, part.length );
            if( last )
            {
                final byte[ ] sealed = bytes.toByteArray( );
                bytes.reset( );
                sealed( sealed );
            }
            from.request( 1 );
            return null;
        }

        @Override
        public CompletionStage<?> onClose( final WebSocket from, final int status, final String reason )
        {
            close( );
            return null;
        }

        @Override
        public void onError( final WebSocket from, final Throwable error )
        {
            log.log( Level.INFO, "Remote session ended: {0}", error.toString( ) );
            close( );
        }
    }

    /**
     * Text that is not sealed: only the server's own words (the page arrived or left) and the key
     * of whoever sees. Anything else in the open is ignored: it could have been written on the way.
     */
    private void plain( final String text )
    {
        final String type;
        final JsonObject message;
        try
        {
            message = JsonParser.parseString( text ).getAsJsonObject( );
            type = message.get( "t" ).getAsString( );
        }
        catch( final RuntimeException e )
        {
            return;
        }
        switch( type )
        {
            case "chave" -> agree( message );
            case "pausa" ->
            {
                queue( current -> crypto = null ); // after what is already leaving: the next page brings a new key
                run( text );
            }
            case "inicio" -> run( text );
            default -> log.log( Level.WARNING, "Remote: \"{0}\" came unsealed: ignored", type );
        }
    }

    private void run( final String text )
    {
        try
        {
            actions.execute( ( ) -> received( text ) );
        }
        catch( final java.util.concurrent.RejectedExecutionException e )
        {
            // closing
        }
    }

    /** A message of whoever sees, sealed with the key of this session; in the order it came. */
    private void sealed( final byte[ ] data )
    {
        final E2E.Session current = crypto;
        try
        {
            if( current == null )
            {
                return; // before the key, or from the page that already left
            }
            final byte[ ] opened = current.open( data );
            if( opened.length > 0 && opened[ 0 ] == 0 )
            {
                run( new String( opened, 1, opened.length - 1, java.nio.charset.StandardCharsets.UTF_8 ) );
            }
        }
        catch( final java.security.GeneralSecurityException e )
        {
            log.log( Level.WARNING, "Remote: a message did not open (changed on the way?): closing", e );
            close( );
        }
    }

    /**
     * Whoever sees sent its key for this session: this side answers with its own, and from then on
     * all goes sealed. When it is another Aizen, the identities of both computers go into the key:
     * the server, or anybody in the middle, cannot stand for either.
     */
    private void agree( final JsonObject message )
    {
        final E2E.Session next = new E2E.Session( );
        try
        {
            final E2E identity = link == null ? null : link.e2e( );
            final boolean aizen = identity != null && identity.known( by ) != null;
            next.agree( message.get( "e" ).getAsString( ), true, aizen ? identity.between( by ) : null );
        }
        catch( final java.security.GeneralSecurityException | RuntimeException e )
        {
            log.log( Level.WARNING, "Remote: bad session key", e );
            close( );
            return;
        }
        final JsonObject answer = message( "chave" );
        answer.addProperty( "e", next.publicKey( ) );
        final String text = answer.toString( );
        queue( current ->
        {
            current.sendText( text, true ).join( );
            crypto = next;
        } );
        run( "{\"t\":\"tudo\"}" ); // the whole screen again, now sealed
    }

    private void received( final String text )
    {
        try
        {
            final JsonObject message = JsonParser.parseString( text ).getAsJsonObject( );
            final ScreenGrabber.Monitor current = monitor;
            final String type = message.get( "t" ).getAsString( );
            if( !allowed( type ) )
            {
                return;
            }
            switch( type )
            {
                case "ok" ->
                {
                    final Long sent = waiting.remove( message.get( "n" ).getAsInt( ) );
                    if( sent != null )
                    {
                        answerMillis = ( answerMillis * 3 + TimeUnit.NANOSECONDS.toMillis( System.nanoTime( ) - sent ) ) / 4;
                    }
                    synchronized( wake )
                    {
                        wake.notifyAll( );
                    }
                }
                case "ping" ->
                {
                    final JsonObject pong = message( "pong" );
                    pong.add( "q", message.get( "q" ) );
                    send( pong );
                }
                case "inicio", "tudo" ->
                {
                    waiting.clear( );
                    whole = true;
                    watched = true;
                    wakeUp( );
                    sendPermissions( );
                    sendGuard( );
                }
                case "pausa" ->
                {
                    watched = false;
                    input.releaseAll( );
                }
                case "monitor" ->
                {
                    input.releaseAll( );
                    wantedMonitor = message.get( "i" ).getAsInt( );
                    whole = true;
                    wakeUp( );
                }
                case "qualidade" ->
                {
                    quality = message.get( "s" ).getAsString( );
                    whole = true;
                    wakeUp( );
                }
                case "m" ->
                {
                    unblock( );
                    move( current, message );
                }
                case "b" ->
                {
                    unblock( );
                    move( current, message );
                    mayCopy( ); // "Copiar" in a menu
                    input.button( message.get( "b" ).getAsInt( ), message.get( "d" ).getAsBoolean( ) );
                    wakeUp( );
                }
                case "w" ->
                {
                    unblock( );
                    input.wheel( message.get( "x" ).getAsInt( ), message.get( "y" ).getAsInt( ) );
                    wakeUp( );
                }
                case "k" ->
                {
                    unblock( );
                    final String name = message.get( "c" ).getAsString( );
                    if( name.equals( "KeyC" ) || name.equals( "KeyX" ) )
                    {
                        mayCopy( );
                    }
                    input.key( name, message.get( "d" ).getAsBoolean( ) );
                    wakeUp( );
                }
                case "c" ->
                {
                    unblock( );
                    final List<String> keys = new ArrayList<>( );
                    for( final JsonElement key : message.getAsJsonArray( "k" ) )
                    {
                        keys.add( key.getAsString( ) );
                    }
                    input.combination( keys );
                    wakeUp( );
                }
                case "x" ->
                {
                    unblock( );
                    input.type( message.get( "s" ).getAsString( ) );
                    wakeUp( );
                }
                case "solta" -> input.releaseAll( );
                case "cola" -> paste( message );
                case "colaimg" -> pastePicture( message );
                case "colaarq" -> pasteFiles( message );
                // Before a right click there: its menu pastes what is here
                case "area" -> putHere( ( ) -> SharedClipboard.putText( message.get( "s" ).getAsString( ) ) );
                case "copia" ->
                {
                    mayCopy( );
                    askedUntil = mayCopyUntil;
                    input.combination( List.of( "ControlLeft", "KeyC" ) );
                }
                case "copiou" -> mayCopy( );
                case "travar" ->
                {
                    input.releaseAll( );
                    RemoteInput.Win.INSTANCE.LockWorkStation( );
                }
                case "preta" ->
                {
                    final String error = guard.darken( message.get( "on" ).getAsBoolean( ), who( by ).replaceFirst( "^O ", "o " ) );
                    if( error != null )
                    {
                        tell( error );
                    }
                    sendGuard( );
                    whole = true; // without the curtain in the picture: the same as before
                    wakeUp( );
                }
                case "bloqueio" ->
                {
                    final String error = guard.block( message.get( "on" ).getAsBoolean( ) );
                    if( error != null )
                    {
                        tell( error );
                    }
                    sendGuard( );
                }
                case "travarsair" ->
                {
                    lockWhenLeaving = message.get( "on" ).getAsBoolean( );
                    sendGuard( );
                }
                case "sair" ->
                {
                    // Leaving on purpose: what it asked for ends now, not when the server gives up waiting
                    input.releaseAll( );
                    guard.end( );
                    if( lockWhenLeaving )
                    {
                        lockWhenLeaving = false;
                        RemoteInput.Win.INSTANCE.LockWorkStation( );
                    }
                }
                case "pasta" -> send( RemoteFiles.list( message.has( "p" ) ? message.get( "p" ).getAsString( ) : "" ) );
                case "baixa" -> giveFiles( message );
                case "recebe" -> takeFiles( message );
                default -> log.log( Level.FINE, "Unknown remote message: {0}", message.get( "t" ) );
            }
        }
        catch( final RuntimeException e )
        {
            log.log( Level.FINE, "Bad remote message", e );
        }
    }

    /** What the person here lets the other side do. */
    private boolean allowed( final String type )
    {
        return switch( type )
        {
            case "m", "b", "w", "k", "c", "x", "travar", "preta", "bloqueio", "travarsair" -> mayControl;
            case "cola", "colaimg", "area", "copia", "copiou" -> mayControl && mayUseClipboard;
            case "colaarq" -> mayControl && mayUseClipboard && mayUseFiles;
            case "pasta", "baixa", "recebe" ->
            {
                // Only looking is only looking: the folders too
                final boolean may = mayControl && mayUseFiles;
                if( !may )
                {
                    final JsonObject refused = message( type.equals( "pasta" ) ? "pasta" : type.equals( "baixa" ) ? "baixou" : "recebeu" );
                    refused.addProperty( "erro", "Quem está lá não deixou mexer nos arquivos." );
                    send( refused );
                }
                yield may;
            }
            default -> true;
        };
    }

    // ---------------------------------------------------------------- the file panel

    /** Files of this computer to the other side, by the server, sealed. */
    private void giveFiles( final JsonObject message )
    {
        final JsonElement number = message.get( "n" );
        final List<File> files;
        try
        {
            files = RemoteFiles.files( message.get( "p" ) );
        }
        catch( final IOException | RuntimeException e )
        {
            final JsonObject answer = message( "baixou" );
            answer.add( "n", number );
            answer.addProperty( "erro", e instanceof IOException ? e.getMessage( ) : "Pedido inválido." );
            send( answer );
            return;
        }
        FileTransfer.sendCopied( link, by, files, false, ( ids, error ) ->
        {
            final JsonObject answer = message( "baixou" );
            answer.add( "n", number );
            if( error != null )
            {
                answer.addProperty( "erro", error );
            }
            else
            {
                final JsonArray list = new JsonArray( );
                for( int i = 0; i < ids.size( ); i++ )
                {
                    final JsonObject file = new JsonObject( );
                    file.addProperty( "id", ids.get( i ) );
                    file.addProperty( "nome", files.get( i ).getName( ) );
                    list.add( file );
                }
                answer.add( "arquivos", list );
            }
            send( answer );
        } );
    }

    /** Files sent from the other side go into a folder here, when they are all here. */
    private void takeFiles( final JsonObject message )
    {
        final JsonElement number = message.get( "n" );
        final Path folder;
        final List<CompletableFuture<Path>> coming = new ArrayList<>( );
        try
        {
            folder = RemoteFiles.path( message.get( "p" ).getAsString( ) );
            for( final JsonElement id : message.getAsJsonArray( "ids" ) )
            {
                final String name = id.getAsString( );
                if( !name.matches( "[0-9a-f]{32}" ) )
                {
                    throw new IOException( "Pedido inválido." );
                }
                coming.add( FileTransfer.arrival( name ).copy( ) );
            }
        }
        catch( final IOException | RuntimeException e )
        {
            final JsonObject answer = message( "recebeu" );
            answer.add( "n", number );
            answer.addProperty( "erro", e instanceof IOException ? e.getMessage( ) : "Pedido inválido." );
            send( answer );
            return;
        }
        CompletableFuture.allOf( coming.toArray( CompletableFuture[ ]::new ) ).orTimeout( 30, TimeUnit.MINUTES ).whenCompleteAsync( ( nothing, error ) ->
        {
            final JsonObject answer = message( "recebeu" );
            answer.add( "n", number );
            answer.addProperty( "p", folder.toString( ) );
            try
            {
                if( error != null )
                {
                    throw error.getCause( ) instanceof IOException io ? io : new IOException( "Os arquivos não chegaram lá." );
                }
                if( !mayControl || !mayUseFiles )
                {
                    throw new IOException( "Quem está lá não deixou mexer nos arquivos." );
                }
                int count = 0;
                for( final CompletableFuture<Path> one : coming )
                {
                    RemoteFiles.put( one.join( ), folder );
                    count++;
                }
                answer.addProperty( "quantos", count );
            }
            catch( final IOException e )
            {
                answer.addProperty( "erro", e.getMessage( ) );
            }
            send( answer );
        }, CLIPBOARD );
    }

    /** When the mouse or a key last checked for a window run as administrator in front. */
    private long checkedAdmin;
    private String adminTold;

    /** Mouse and keyboard from far away do not go into a window run as administrator: it is taken out of the front. */
    private void unblock( )
    {
        final long now = System.nanoTime( );
        if( now - checkedAdmin < TimeUnit.MILLISECONDS.toNanos( 400 ) )
        {
            return;
        }
        checkedAdmin = now;
        final String title = RemoteInput.leaveAdminWindow( );
        if( title == null )
        {
            return;
        }
        log.log( Level.INFO, "Remote screen: the window in front ran as administrator, focus moved to the taskbar" );
        if( !title.equals( adminTold ) )
        {
            adminTold = title;
            final JsonObject told = message( "recado" );
            told.addProperty( "s", "Uma janela de administrador estava na frente" + ( title.isBlank( ) ? "" : " (" + title + ")" )
                    + ". Ela não aceita mouse nem teclado de longe: tirei ela da frente (ela continua aberta)." );
            send( told );
        }
    }

    private void move( final ScreenGrabber.Monitor current, final JsonObject message )
    {
        if( current != null )
        {
            input.move( current, message.get( "x" ).getAsDouble( ), message.get( "y" ).getAsDouble( ) );
        }
    }

    // ---------------------------------------------------------------- clipboard

    /** What was copied there is put here, and pasted with Ctrl+V. */
    private void paste( final JsonObject message )
    {
        final String text = message.get( "s" ).getAsString( );
        if( !text.isEmpty( ) && !putHere( ( ) -> SharedClipboard.putText( text ) ) )
        {
            return;
        }
        // From Ctrl+V the Ctrl is already down here; from the menu it is not
        input.combination( message.has( "tecla" ) ? List.of( "ControlLeft", "KeyV" ) : List.of( "KeyV" ) );
        wakeUp( );
    }

    private void pastePicture( final JsonObject message )
    {
        final String picture = message.get( "s" ).getAsString( );
        if( putHere( ( ) -> SharedClipboard.putPicture( picture ) ) )
        {
            input.combination( List.of( "ControlLeft", "KeyV" ) );
            wakeUp( );
        }
    }

    /** Puts something from the other side in the clipboard, without taking it for something copied here. */
    private boolean putHere( final BooleanSupplier put )
    {
        synchronized( clipboardLock )
        {
            final boolean done = put.getAsBoolean( );
            knownClipboard = SharedClipboard.sequence( );
            return done;
        }
    }

    /** Files copied there: they come by the server; here they can be pasted when all are here. */
    private void pasteFiles( final JsonObject message )
    {
        final List<CompletableFuture<Path>> coming = new ArrayList<>( );
        for( final JsonElement id : message.getAsJsonArray( "ids" ) )
        {
            coming.add( FileTransfer.arrival( id.getAsString( ) ).copy( ) );
        }
        final boolean press = message.has( "tecla" ) && message.get( "tecla" ).getAsBoolean( );
        final long start = System.nanoTime( );
        CompletableFuture.allOf( coming.toArray( CompletableFuture[ ]::new ) ).orTimeout( 30, TimeUnit.MINUTES ).whenCompleteAsync( ( nothing, error ) ->
        {
            if( !open )
            {
                return;
            }
            final JsonObject done = message( "colou" );
            final List<File> files = error != null ? List.of( ) : coming.stream( ).map( one -> one.join( ).toFile( ) ).toList( );
            if( error != null )
            {
                done.addProperty( "erro", error.getCause( ) instanceof IOException ? error.getCause( ).getMessage( ) : "Os arquivos não chegaram lá." );
            }
            else if( !putHere( ( ) -> SharedClipboard.putFiles( files ) ) )
            {
                done.addProperty( "erro", "Os arquivos chegaram lá, em Downloads, na pasta Aizen, mas não consegui colar." );
            }
            else
            {
                // After a long wait the user may be doing something else: then they press Ctrl+V
                final boolean now = press && System.nanoTime( ) - start < PASTE_BY_ITSELF_NANOS;
                if( now )
                {
                    input.combination( List.of( "ControlLeft", "KeyV" ) );
                    wakeUp( );
                }
                done.addProperty( "colado", now );
            }
            send( done );
        }, CLIPBOARD );
    }

    /** Whoever is controlling may copy something now: if the clipboard changes soon, it goes to them. */
    private void mayCopy( )
    {
        mayCopyUntil = System.nanoTime( ) + TimeUnit.SECONDS.toNanos( 2 );
    }

    /**
     * Something was copied here right after a key or a click of whoever is controlling: it goes
     * to their clipboard. Only then: what the person at this computer copies is never sent.
     */
    private void watchClipboard( )
    {
        synchronized( clipboardLock )
        {
            final int now = SharedClipboard.sequence( );
            if( now == knownClipboard )
            {
                return;
            }
            knownClipboard = now;
        }
        if( System.nanoTime( ) - mayCopyUntil < 0 )
        {
            // Some programs write it in parts: only the last change is read
            final int change = clipboardChange.incrementAndGet( );
            CompletableFuture.delayedExecutor( 120, TimeUnit.MILLISECONDS, CLIPBOARD ).execute( ( ) ->
            {
                if( open && change == clipboardChange.get( ) )
                {
                    sendCopied( );
                }
            } );
        }
    }

    private void sendCopied( )
    {
        final boolean askedFor = System.nanoTime( ) - askedUntil < 0;
        askedUntil = System.nanoTime( );
        final SharedClipboard.Content copied = SharedClipboard.read( );
        final JsonObject answer = message( "clip" );
        if( copied.files( ) != null )
        {
            sendCopiedFiles( copied.files( ), askedFor );
        }
        else if( copied.text( ) != null )
        {
            answer.addProperty( "s", copied.text( ) );
            send( answer );
        }
        else if( copied.picture( ) != null )
        {
            answer.addProperty( "img", copied.picture( ) );
            send( answer );
        }
    }

    private void sendCopiedFiles( final List<File> files, final boolean askedFor )
    {
        final long size = files.stream( ).mapToLong( File::length ).sum( );
        if( size > BY_ITSELF_BYTES && !askedFor )
        {
            tell( "São " + size / 1_000_000 + " MB: só trago se você pedir. É em Ações > Copiar de lá para cá, ou pelo painel de Arquivos." );
            return;
        }
        FileTransfer.sendCopied( link, by, files, false, ( ids, error ) ->
        {
            if( error != null )
            {
                tell( error );
                return;
            }
            final JsonArray list = new JsonArray( );
            for( int i = 0; i < ids.size( ); i++ )
            {
                final JsonObject file = new JsonObject( );
                file.addProperty( "id", ids.get( i ) );
                file.addProperty( "nome", files.get( i ).getName( ) );
                list.add( file );
            }
            final JsonObject answer = message( "clip" );
            answer.add( "arquivos", list );
            send( answer );
        } );
    }

    private void tell( final String text )
    {
        final JsonObject note = message( "recado" );
        note.addProperty( "s", text );
        send( note );
    }

    // ---------------------------------------------------------------- the screen

    private void wakeUp( )
    {
        synchronized( wake )
        {
            hurry = true;
            wake.notifyAll( );
        }
    }

    /** Waits, less if something was done from the other side. */
    private void pause( final long millis ) throws InterruptedException
    {
        synchronized( wake )
        {
            final long end = System.nanoTime( ) + TimeUnit.MILLISECONDS.toNanos( millis );
            for( long left = millis; !hurry && left > 0; left = TimeUnit.NANOSECONDS.toMillis( end - System.nanoTime( ) ) )
            {
                wake.wait( left );
            }
            hurry = false;
        }
    }

    private void screenLoop( )
    {
        ScreenGrabber grabber = null;
        // Pixels being made into JPEG, by the memory they are in
        final Map<int[ ], CompletableFuture<Void>> encoding = new java.util.IdentityHashMap<>( );
        int[ ] now = null;
        int[ ] before = null;
        boolean[ ] rough = null; // tiles sent quickly, to be sent again with quality
        long lastChange = 0;
        long lastMonitors = 0;
        int number = 0;
        int failures = 0;
        String cursor = "";
        long place = Long.MIN_VALUE; // where the mouse was last said to be
        // "Automático" on a slow connection: a smaller picture, as RustDesk does, until it is quick again
        boolean small = false;
        long slowSince = 0;
        long quickSince = 0;
        try
        {
            while( open && System.nanoTime( ) - lastHeard < SILENCE_NANOS )
            {
                if( !watched )
                {
                    pause( 500 );
                    continue;
                }
                watchClipboard( );
                if( waiting.size( ) >= MAX_WAITING )
                {
                    synchronized( wake )
                    {
                        if( waiting.size( ) >= MAX_WAITING )
                        {
                            wake.wait( 250 );
                        }
                    }
                    continue;
                }

                final long start = System.nanoTime( );
                final boolean wasSmall = small;
                if( !quality.equals( "auto" ) )
                {
                    small = false;
                }
                else if( !small )
                {
                    slowSince = answerMillis <= SLOW_MILLIS ? 0 : slowSince != 0 ? slowSince : start;
                    small = slowSince != 0 && start - slowSince > TimeUnit.SECONDS.toNanos( 3 );
                }
                else
                {
                    quickSince = answerMillis >= QUICK_MILLIS ? 0 : quickSince != 0 ? quickSince : start;
                    small = quickSince == 0 || start - quickSince < TimeUnit.SECONDS.toNanos( 10 );
                }
                if( small != wasSmall )
                {
                    slowSince = 0;
                    quickSince = 0;
                    lastMonitors = 0; // the grabber is made again below
                }
                // The monitors can change at any time (a cable, the resolution): look now and then
                if( whole || start - lastMonitors > TimeUnit.SECONDS.toNanos( 3 ) )
                {
                    lastMonitors = start;
                    final List<ScreenGrabber.Monitor> all = ScreenGrabber.monitors( );
                    if( all.isEmpty( ) )
                    {
                        pause( 1000 );
                        continue;
                    }
                    final int index = wantedMonitor >= 0 && wantedMonitor < all.size( ) ? wantedMonitor : 0;
                    final int maxWidth = switch( quality )
                    {
                        case "nitido" -> 3840;
                        case "rapido" -> 1366;
                        default -> small ? 1366 : 1920;
                    };
                    final ScreenGrabber.Monitor chosen = all.get( index );
                    final boolean fast = quality.equals( "rapido" );
                    if( grabber == null || !grabber.monitor( ).equals( chosen ) || grabber.width( ) != Math.min( maxWidth, chosen.width( ) ) || grabber.fast( ) != fast )
                    {
                        if( grabber != null )
                        {
                            grabber.close( );
                        }
                        grabber = null;
                        grabber = new ScreenGrabber( chosen, maxWidth, fast );
                        encoding.clear( );
                        now = new int[ grabber.width( ) * grabber.height( ) ];
                        before = new int[ now.length ];
                        rough = new boolean[ tiles( grabber.width( ) ) * tiles( grabber.height( ) ) ];
                        whole = true;
                    }
                    monitor = chosen;
                    if( whole )
                    {
                        send( monitorsMessage( all, index ) );
                        cursor = "";
                        place = Long.MIN_VALUE;
                    }
                }

                final RemoteInput.Shown shown = RemoteInput.cursor( );
                if( !shown.shape( ).equals( cursor ) )
                {
                    cursor = shown.shape( );
                    final JsonObject change = message( "cursor" );
                    change.addProperty( "s", cursor );
                    send( change );
                }
                // Where the mouse is: the phone draws it, since the picture does not have it
                final long spot = where( shown, monitor );
                if( spot != place )
                {
                    place = spot;
                    final JsonObject change = message( "pos" );
                    change.addProperty( "x", place < 0 ? -1 : ( place >> 16 ) / 10000.0 );
                    change.addProperty( "y", place < 0 ? -1 : ( place & 0xFFFF ) / 10000.0 );
                    send( change );
                }

                // A picture still being made into JPEG reads this memory: the next one waits for it
                final CompletableFuture<Void> using = encoding.remove( now );
                if( using != null )
                {
                    using.join( );
                }
                if( !grabber.grab( now ) )
                {
                    // The lock screen and the administrator questions belong to Windows alone
                    if( failures++ == 3 )
                    {
                        final JsonObject notice = message( "aviso" );
                        notice.addProperty( "s", "O Windows de lá está travado ou pedindo permissão de administrador. Essa tela só aparece no próprio computador." );
                        send( notice );
                    }
                    whole = true;
                    pause( 400 );
                    continue;
                }
                failures = 0;

                final int width = grabber.width( );
                final int height = grabber.height( );
                final boolean everything = whole;
                whole = false;
                final boolean[ ] changed = everything ? all( rough.length ) : changes( before, now, width, height );
                final boolean any = everything || contains( changed );
                if( any )
                {
                    lastChange = start;
                    for( int i = 0; i < changed.length; i++ )
                    {
                        rough[ i ] |= changed[ i ];
                    }
                    number++;
                    encoding.put( now, sendPieces( number, now, width, height, pieces( changed, width, height ), roughQuality( ) ) );
                    final int[ ] swap = before;
                    before = now;
                    now = swap;
                }
                else if( start - lastChange > TimeUnit.MILLISECONDS.toNanos( 250 ) && waiting.isEmpty( ) && contains( rough ) )
                {
                    // Still for a moment: the same places again, sharp. A few at a time, so a change is not held back
                    final boolean[ ] some = new boolean[ rough.length ];
                    int left = 160;
                    for( int i = 0; i < rough.length && left > 0; i++ )
                    {
                        if( rough[ i ] )
                        {
                            some[ i ] = true;
                            rough[ i ] = false;
                            left--;
                        }
                    }
                    number++;
                    encoding.put( now, sendPieces( number, now, width, height, pieces( some, width, height ), FINE ) );
                }

                final long idle = System.nanoTime( ) - lastChange;
                final long step = idle > TimeUnit.SECONDS.toNanos( 5 ) ? TimeUnit.MILLISECONDS.toNanos( 90 ) : FRAME_NANOS;
                final long rest = TimeUnit.NANOSECONDS.toMillis( step - ( System.nanoTime( ) - start ) );
                pause( Math.max( 1, rest ) );
            }
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
        }
        catch( final RuntimeException | Error e )
        {
            log.log( Level.WARNING, "The remote screen stopped", e );
        }
        finally
        {
            if( grabber != null )
            {
                grabber.close( );
            }
            close( );
        }
    }

    /** The mouse on the monitor being seen, in ten-thousandths of its width and height (x << 16 | y); -1 when hidden or elsewhere. */
    private static long where( final RemoteInput.Shown shown, final ScreenGrabber.Monitor on )
    {
        if( on == null || !shown.visible( ) || shown.x( ) < on.left( ) || shown.y( ) < on.top( )
            || shown.x( ) >= on.left( ) + on.width( ) || shown.y( ) >= on.top( ) + on.height( ) )
        {
            return -1;
        }
        final long x = Math.round( ( shown.x( ) - on.left( ) ) * 10000.0 / Math.max( 1, on.width( ) - 1 ) );
        final long y = Math.round( ( shown.y( ) - on.top( ) ) * 10000.0 / Math.max( 1, on.height( ) - 1 ) );
        return x << 16 | y;
    }

    /** Less quality while the answers take long, so it keeps up with the mouse. */
    private float roughQuality( )
    {
        return switch( quality )
        {
            case "nitido" -> 0.85f;
            case "rapido" -> 0.45f;
            default -> answerMillis > 300 ? 0.45f : answerMillis > 160 ? 0.6f : 0.75f;
        };
    }

    private static int tiles( final int size )
    {
        return ( size + TILE - 1 ) / TILE;
    }

    private static boolean[ ] all( final int count )
    {
        final boolean[ ] all = new boolean[ count ];
        Arrays.fill( all, true );
        return all;
    }

    private static boolean contains( final boolean[ ] tiles )
    {
        for( final boolean tile : tiles )
        {
            if( tile )
            {
                return true;
            }
        }
        return false;
    }

    /** The 64 x 64 squares that are different between two pictures. */
    static boolean[ ] changes( final int[ ] before, final int[ ] now, final int width, final int height )
    {
        final int columns = tiles( width );
        final boolean[ ] changed = new boolean[ columns * tiles( height ) ];
        for( int y = 0; y < height; y++ )
        {
            final int line = y * width;
            if( Arrays.equals( before, line, line + width, now, line, line + width ) )
            {
                continue;
            }
            final int row = y / TILE * columns;
            for( int column = 0; column < columns; column++ )
            {
                if( !changed[ row + column ] )
                {
                    final int from = line + column * TILE;
                    final int to = Math.min( from + TILE, line + width );
                    changed[ row + column ] = !Arrays.equals( before, from, to, now, from, to );
                }
            }
        }
        return changed;
    }

    /** Joins neighbouring squares into bigger pieces. */
    static List<Piece> pieces( final boolean[ ] tiles, final int width, final int height )
    {
        final int columns = tiles( width );
        final int rows = tiles( height );
        final boolean[ ] left = tiles.clone( );
        final List<Piece> pieces = new ArrayList<>( );
        for( int row = 0; row < rows; row++ )
        {
            for( int column = 0; column < columns; column++ )
            {
                if( !left[ row * columns + column ] )
                {
                    continue;
                }
                int end = column;
                while( end < columns && left[ row * columns + end ] )
                {
                    end++;
                }
                int bottom = row + 1;
                grow: while( bottom < rows && ( bottom - row ) * TILE < MAX_PIECE_HEIGHT )
                {
                    for( int c = column; c < end; c++ )
                    {
                        if( !left[ bottom * columns + c ] )
                        {
                            break grow;
                        }
                    }
                    bottom++;
                }
                for( int r = row; r < bottom; r++ )
                {
                    Arrays.fill( left, r * columns + column, r * columns + end, false );
                }
                final int x = column * TILE;
                final int y = row * TILE;
                pieces.add( new Piece( x, y, Math.min( width, end * TILE ) - x, Math.min( height, bottom * TILE ) - y ) );
                column = end;
            }
        }
        return pieces;
    }

    /**
     * The JPEGs are made by several threads while the next picture is taken; the sender puts
     * them together in order.
     *
     * @return done when the pixels are not read any more
     */
    private CompletableFuture<Void> sendPieces( final int number, final int[ ] pixels, final int width, final int height, final List<Piece> pieces, final float quality )
    {
        final DirectColorModel colors = new DirectColorModel( 24, 0xFF0000, 0xFF00, 0xFF );
        final WritableRaster raster = Raster.createPackedRaster( new DataBufferInt( pixels, pixels.length ), width, height, width,
                                                                 new int[ ] { 0xFF0000, 0xFF00, 0xFF }, new Point( 0, 0 ) );
        final BufferedImage image = new BufferedImage( colors, raster, false, null );
        final List<CompletableFuture<byte[ ]>> pictures = new ArrayList<>( );
        for( final Piece piece : pieces )
        {
            pictures.add( CompletableFuture.supplyAsync( ( ) -> jpeg( image.getSubimage( piece.x, piece.y, piece.width, piece.height ), quality ), ENCODERS ) );
        }
        waiting.put( number, System.nanoTime( ) );
        queue( current ->
        {
            int size = 10;
            for( final CompletableFuture<byte[ ]> picture : pictures )
            {
                size += 12 + picture.join( ).length;
            }
            final ByteBuffer frame = ByteBuffer.allocate( size );
            frame.putInt( number ).putShort( (short)width ).putShort( (short)height ).putShort( (short)pieces.size( ) );
            for( int i = 0; i < pieces.size( ); i++ )
            {
                final Piece piece = pieces.get( i );
                final byte[ ] picture = pictures.get( i ).join( );
                frame.putShort( (short)piece.x ).putShort( (short)piece.y ).putShort( (short)piece.width ).putShort( (short)piece.height );
                frame.putInt( picture.length ).put( picture );
            }
            sendSealed( current, 1, frame.array( ) );
        } );
        return CompletableFuture.allOf( pictures.toArray( CompletableFuture[ ]::new ) ).exceptionally( error -> null );
    }

    private static byte[ ] jpeg( final BufferedImage image, final float quality )
    {
        final ImageWriter writer = WRITER.get( );
        final ImageWriteParam settings = writer.getDefaultWriteParam( );
        settings.setCompressionMode( ImageWriteParam.MODE_EXPLICIT );
        settings.setCompressionQuality( quality );
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream( 16 * 1024 );
        try( MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream( bytes ) )
        {
            writer.setOutput( out );
            writer.write( null, new IIOImage( image, null, null ), settings );
        }
        catch( final IOException e )
        {
            throw new java.io.UncheckedIOException( e );
        }
        finally
        {
            writer.setOutput( null );
        }
        return bytes.toByteArray( );
    }

    // ---------------------------------------------------------------- what leaves

    private static JsonObject monitorsMessage( final List<ScreenGrabber.Monitor> all, final int current )
    {
        final JsonArray list = new JsonArray( );
        for( final ScreenGrabber.Monitor one : all )
        {
            final JsonObject item = new JsonObject( );
            item.addProperty( "w", one.width( ) );
            item.addProperty( "h", one.height( ) );
            item.addProperty( "p", one.primary( ) );
            list.add( item );
        }
        final JsonObject message = message( "monitores" );
        message.add( "lista", list );
        message.addProperty( "atual", current );
        return message;
    }

    private static JsonObject message( final String type )
    {
        final JsonObject message = new JsonObject( );
        message.addProperty( "t", type );
        return message;
    }

    /** Leaves sealed, or not at all (no key yet: nobody to see it). */
    private void send( final JsonObject message )
    {
        final byte[ ] text = message.toString( ).getBytes( java.nio.charset.StandardCharsets.UTF_8 );
        queue( current -> sendSealed( current, 0, text ) );
    }

    /** Only in the sender's thread: the numbers of the messages follow the order they leave. */
    private void sendSealed( final WebSocket current, final int kind, final byte[ ] data )
    {
        final E2E.Session key = crypto;
        if( key == null || !key.ready( ) )
        {
            return;
        }
        try
        {
            current.sendBinary( ByteBuffer.wrap( key.seal( kind, data ) ), true ).join( );
        }
        catch( final java.security.GeneralSecurityException e )
        {
            throw new IllegalStateException( e );
        }
    }

    private void queue( final Consumer<WebSocket> sending )
    {
        try
        {
            sender.execute( ( ) ->
            {
                try
                {
                    sending.accept( socket );
                }
                catch( final RuntimeException e )
                {
                    close( );
                }
            } );
        }
        catch( final java.util.concurrent.RejectedExecutionException e )
        {
            log.log( Level.FINE, "Closing, not sent" );
        }
    }

    private static java.util.concurrent.ThreadFactory daemon( final String name )
    {
        return task ->
        {
            final Thread thread = new Thread( task, name );
            thread.setDaemon( true );
            return thread;
        };
    }
}
