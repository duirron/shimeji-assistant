package com.group_finity.mascot.assistant;

import java.awt.Point;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.DirectColorModel;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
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
    private static final long FRAME_NANOS = TimeUnit.MILLISECONDS.toNanos( 33 );
    private static final int MAX_CLIPBOARD = 400_000;
    private static final float FINE = 0.93f;

    private static final Set<RemoteHost> OPEN = ConcurrentHashMap.newKeySet( );
    private static final HttpClient HTTP = HttpClient.newBuilder( ).connectTimeout( Duration.ofSeconds( 10 ) ).build( );
    private static final ExecutorService ENCODERS = Executors.newFixedThreadPool(
            Math.max( 2, Math.min( 6, Runtime.getRuntime( ).availableProcessors( ) / 2 ) ), daemon( "Shimeji remote pictures" ) );
    private static final ThreadLocal<ImageWriter> WRITER = ThreadLocal.withInitial( ( ) -> ImageIO.getImageWritersByFormatName( "jpeg" ).next( ) );

    private record Piece( int x, int y, int width, int height )
    {
    }

    private final Runnable ended;
    private final RemoteInput input = new RemoteInput( );
    /** Messages leave one at a time: a WebSocket takes the next only after the previous. */
    private final ExecutorService sender = Executors.newSingleThreadExecutor( daemon( "Shimeji remote sender" ) );
    private final ExecutorService actions = Executors.newSingleThreadExecutor( daemon( "Shimeji remote input" ) );
    private final Object wake = new Object( );
    private final Map<Integer, Long> waiting = new ConcurrentHashMap<>( );

    private volatile WebSocket socket;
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

    private RemoteHost( final Runnable ended )
    {
        this.ended = ended;
    }

    static boolean isBeingSeen( )
    {
        return !OPEN.isEmpty( );
    }

    static void closeAll( )
    {
        OPEN.forEach( RemoteHost::close );
    }

    /**
     * Connects to the server for a session somebody asked for. Blocks until connected.
     *
     * @param ended called once when it is over
     */
    static void open( final String url, final String token, final String session, final Runnable ended ) throws IOException
    {
        final RemoteHost host = new RemoteHost( ended );
        try
        {
            HTTP.newWebSocketBuilder( ).connectTimeout( Duration.ofSeconds( 10 ) )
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
        OPEN.add( host );
        if( !host.open )
        {
            OPEN.remove( host ); // it was closed while opening
            return;
        }
        final Thread screen = new Thread( host::screenLoop, "Shimeji remote screen" );
        screen.setDaemon( true );
        screen.start( );
    }

    private void close( )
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
                try
                {
                    actions.execute( ( ) -> received( message ) );
                }
                catch( final java.util.concurrent.RejectedExecutionException e )
                {
                    return null; // closing
                }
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

    private void received( final String text )
    {
        try
        {
            final JsonObject message = JsonParser.parseString( text ).getAsJsonObject( );
            final ScreenGrabber.Monitor current = monitor;
            switch( message.get( "t" ).getAsString( ) )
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
                case "m" -> move( current, message );
                case "b" ->
                {
                    move( current, message );
                    input.button( message.get( "b" ).getAsInt( ), message.get( "d" ).getAsBoolean( ) );
                    wakeUp( );
                }
                case "w" ->
                {
                    input.wheel( message.get( "x" ).getAsInt( ), message.get( "y" ).getAsInt( ) );
                    wakeUp( );
                }
                case "k" ->
                {
                    input.key( message.get( "c" ).getAsString( ), message.get( "d" ).getAsBoolean( ) );
                    wakeUp( );
                }
                case "c" ->
                {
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
                    input.type( message.get( "s" ).getAsString( ) );
                    wakeUp( );
                }
                case "solta" -> input.releaseAll( );
                case "cola" -> paste( message );
                case "copia" ->
                {
                    final int before = RemoteInput.Win.INSTANCE.GetClipboardSequenceNumber( );
                    input.combination( List.of( "ControlLeft", "KeyC" ) );
                    sendCopied( before );
                }
                case "copiou" -> sendCopied( -1 );
                case "travar" ->
                {
                    input.releaseAll( );
                    RemoteInput.Win.INSTANCE.LockWorkStation( );
                }
                default -> log.log( Level.FINE, "Unknown remote message: {0}", message.get( "t" ) );
            }
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
        }
        catch( final RuntimeException e )
        {
            log.log( Level.FINE, "Bad remote message", e );
        }
    }

    private void move( final ScreenGrabber.Monitor current, final JsonObject message )
    {
        if( current != null )
        {
            input.move( current, message.get( "x" ).getAsDouble( ), message.get( "y" ).getAsDouble( ) );
        }
    }

    // ---------------------------------------------------------------- clipboard (text only)

    private void paste( final JsonObject message ) throws InterruptedException
    {
        final String text = message.get( "s" ).getAsString( );
        if( !text.isEmpty( ) )
        {
            for( int attempt = 0; ; attempt++ )
            {
                try
                {
                    Toolkit.getDefaultToolkit( ).getSystemClipboard( ).setContents( new StringSelection( text ), null );
                    break;
                }
                catch( final IllegalStateException e ) // another program is using it
                {
                    if( attempt == 5 )
                    {
                        return;
                    }
                    Thread.sleep( 40 );
                }
            }
        }
        // From Ctrl+V the Ctrl is already down here; from the menu it is not
        input.combination( message.has( "tecla" ) ? List.of( "ControlLeft", "KeyV" ) : List.of( "KeyV" ) );
        wakeUp( );
    }

    /**
     * Something was copied here by whoever is controlling: it goes to their clipboard. Only
     * then: what the person at this computer copies is never sent.
     *
     * @param before the clipboard's number before copying; -1 = the copy was just asked
     */
    private void sendCopied( final int before ) throws InterruptedException
    {
        for( int i = 0; before >= 0 && i < 15 && RemoteInput.Win.INSTANCE.GetClipboardSequenceNumber( ) == before; i++ )
        {
            Thread.sleep( 30 );
        }
        if( before >= 0 && RemoteInput.Win.INSTANCE.GetClipboardSequenceNumber( ) == before )
        {
            return; // nothing was selected
        }
        Thread.sleep( before < 0 ? 200 : 40 );
        try
        {
            final Object data = Toolkit.getDefaultToolkit( ).getSystemClipboard( ).getData( DataFlavor.stringFlavor );
            if( data instanceof final String text && !text.isEmpty( ) && text.length( ) <= MAX_CLIPBOARD )
            {
                final JsonObject answer = message( "clip" );
                answer.addProperty( "s", text );
                send( answer );
            }
        }
        catch( final Exception e )
        {
            log.log( Level.FINE, "No text in the clipboard", e );
        }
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
        int[ ] now = null;
        int[ ] before = null;
        boolean[ ] rough = null; // tiles sent quickly, to be sent again with quality
        long lastChange = 0;
        long lastMonitors = 0;
        int number = 0;
        int failures = 0;
        String cursor = "";
        try
        {
            while( open && System.nanoTime( ) - lastHeard < SILENCE_NANOS )
            {
                if( !watched )
                {
                    pause( 500 );
                    continue;
                }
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
                        default -> 1920;
                    };
                    final ScreenGrabber.Monitor chosen = all.get( index );
                    if( grabber == null || !grabber.monitor( ).equals( chosen ) || grabber.width( ) != Math.min( maxWidth, chosen.width( ) ) )
                    {
                        if( grabber != null )
                        {
                            grabber.close( );
                        }
                        grabber = null;
                        grabber = new ScreenGrabber( chosen, maxWidth );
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
                    }
                }

                final String shown = RemoteInput.cursor( );
                if( !shown.equals( cursor ) )
                {
                    cursor = shown;
                    final JsonObject change = message( "cursor" );
                    change.addProperty( "s", shown );
                    send( change );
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
                    sendPieces( number, now, width, height, pieces( changed, width, height ), roughQuality( ) );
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
                    sendPieces( number, now, width, height, pieces( some, width, height ), FINE );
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

    private void sendPieces( final int number, final int[ ] pixels, final int width, final int height, final List<Piece> pieces, final float quality )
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
        frame.flip( );
        waiting.put( number, System.nanoTime( ) );
        queue( current -> current.sendBinary( frame, true ).join( ) );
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

    private void send( final JsonObject message )
    {
        final String text = message.toString( );
        queue( current -> current.sendText( text, true ).join( ) );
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
