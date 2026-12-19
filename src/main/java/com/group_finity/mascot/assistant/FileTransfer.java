package com.group_finity.mascot.assistant;

import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FileDialog;
import java.awt.Frame;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.group_finity.mascot.notify.Notification;
import com.group_finity.mascot.notify.NotificationCenter;
import com.group_finity.mascot.notify.NotifyConfig;
import com.group_finity.mascot.notify.NotifyService;

/**
 * Files to and from the other computers, through the server (files.js in the hub). What arrives
 * is only saved, in Downloads\Aizen: it is never opened, and Windows is told that it came from
 * outside, so it warns before running a program.
 */
final class FileTransfer
{
    private static final Logger log = Logger.getLogger( FileTransfer.class.getName( ) );

    /** The panel's name as a destination. */
    static final String PANEL = "painel";

    /** Left free on the disk after a file arrives. */
    private static final long KEEP_FREE = 500L * 1024 * 1024;

    private static final ExecutorService SENDER = worker( "Shimeji file sender" );
    private static final ExecutorService RECEIVER = worker( "Shimeji file receiver" );

    /** Files being received (false) or already here (true), by id: the server offers again until it knows. */
    private static final Map<String, Boolean> RECEIVED = new ConcurrentHashMap<>( );

    /** Files copied on the other side, by id, for whoever pastes them here. */
    private static final Map<String, CompletableFuture<Path>> ARRIVALS = new ConcurrentHashMap<>( );
    /** Inside the folder of what arrives: each in its own folder, so the names stay as they are. */
    private static final String COPIED = "copiados";
    private static final long KEEP_COPIED_MILLIS = TimeUnit.DAYS.toMillis( 2 );

    private FileTransfer( )
    {
    }

    private static ExecutorService worker( final String name )
    {
        return Executors.newSingleThreadExecutor( r ->
        {
            final Thread thread = new Thread( r, name );
            thread.setDaemon( true );
            return thread;
        } );
    }

    // ---------------------------------------------------------------- sending

    /** Asks which files and sends them. Swing thread. */
    static void choose( final ServerLink link, final String to )
    {
        final FileDialog dialog = new FileDialog( (Frame)null, "Mandar para " + to, FileDialog.LOAD );
        dialog.setMultipleMode( true );
        dialog.setAlwaysOnTop( true );
        dialog.setVisible( true );
        send( link, to, List.of( dialog.getFiles( ) ), text -> Assistant.say( text, null, "enviar-arquivo" ) );
    }

    /** @param tell gets what happened with each file, in the Swing thread */
    static void send( final ServerLink link, final String to, final List<File> files, final Consumer<String> tell )
    {
        for( final File file : files )
        {
            if( file.isDirectory( ) )
            {
                tell.accept( "Pasta não dá: compacte \"" + file.getName( ) + "\" em um zip e mande o zip." );
                continue;
            }
            if( !file.isFile( ) || file.length( ) == 0 )
            {
                tell.accept( "O arquivo \"" + file.getName( ) + "\" está vazio ou não existe." );
                continue;
            }
            final Progress progress = new Progress( file.getName( ), to );
            SENDER.execute( ( ) ->
            {
                String reply;
                try
                {
                    reply = progress.cancelled ? null : link.sendFile( file.toPath( ), to, progress::sent );
                }
                catch( final IOException e )
                {
                    log.log( Level.WARNING, "File not sent", e );
                    reply = progress.cancelled ? null : "Não consegui mandar. O arquivo pode estar aberto em outro programa, ou a internet caiu.";
                }
                final String text = reply;
                SwingUtilities.invokeLater( ( ) ->
                {
                    progress.dispose( );
                    if( text != null )
                    {
                        tell.accept( file.getName( ) + ": " + text );
                    }
                } );
            } );
        }
    }

    /**
     * Sends files that were copied, for the other side to paste. Any thread.
     *
     * @param show a little window with how much has gone
     * @param done gets the files' numbers, or else why not
     */
    static void sendCopied( final ServerLink link, final String to, final List<File> files, final boolean show,
                            final BiConsumer<List<String>, String> done )
    {
        for( final File file : files )
        {
            if( !file.isFile( ) || file.length( ) == 0 )
            {
                done.accept( null, file.isDirectory( ) ? "Pasta não dá para copiar: compacte \"" + file.getName( ) + "\" em um zip e copie o zip."
                                                       : "O arquivo \"" + file.getName( ) + "\" está vazio ou não existe." );
                return;
            }
        }
        SENDER.execute( ( ) ->
        {
            final List<String> ids = new ArrayList<>( );
            Progress progress = null;
            try
            {
                for( final File file : files )
                {
                    if( show )
                    {
                        progress = newProgress( file.getName( ), to );
                    }
                    final Progress shown = progress;
                    ids.add( link.sendCopied( file.toPath( ), to, ( bytes, total ) ->
                    {
                        if( shown != null )
                        {
                            shown.sent( bytes, total );
                        }
                    } ) );
                    close( progress );
                }
                done.accept( ids, null );
            }
            catch( final IOException | RuntimeException e )
            {
                log.log( Level.WARNING, "Copied files not sent", e );
                close( progress );
                final String why = e.getMessage( );
                done.accept( null, progress != null && progress.cancelled ? "Tudo bem, não mandei."
                                   : why != null && why.endsWith( "." ) ? why
                                   : "Não consegui mandar os arquivos. Um deles pode estar aberto em outro programa, ou a internet caiu." );
            }
        } );
    }

    private static Progress newProgress( final String file, final String to ) throws IOException
    {
        final Progress[ ] made = new Progress[ 1 ];
        try
        {
            SwingUtilities.invokeAndWait( ( ) -> made[ 0 ] = new Progress( file, to ) );
        }
        catch( final InterruptedException | InvocationTargetException e )
        {
            throw new IOException( e );
        }
        return made[ 0 ];
    }

    private static void close( final Progress progress )
    {
        if( progress != null )
        {
            SwingUtilities.invokeLater( progress::dispose );
        }
    }

    /** Completed when the copied file with this number, sent from the other side, is here. */
    static CompletableFuture<Path> arrival( final String id )
    {
        return ARRIVALS.computeIfAbsent( id, any -> new CompletableFuture<>( ) );
    }

    /** Lets files be dropped on a component. */
    static void acceptDrops( final JComponent component, final Consumer<List<File>> dropped )
    {
        component.setTransferHandler( new TransferHandler( )
        {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean canImport( final TransferSupport support )
            {
                return support.isDrop( ) && support.isDataFlavorSupported( DataFlavor.javaFileListFlavor );
            }

            @Override
            @SuppressWarnings( "unchecked" )
            public boolean importData( final TransferSupport support )
            {
                if( !canImport( support ) )
                {
                    return false;
                }
                try
                {
                    dropped.accept( (List<File>)support.getTransferable( ).getTransferData( DataFlavor.javaFileListFlavor ) );
                    return true;
                }
                catch( final UnsupportedFlavorException | IOException e )
                {
                    log.log( Level.INFO, "Could not read the dropped files: {0}", e.toString( ) );
                    return false;
                }
            }
        } );
    }

    /** A little window with how much of the file has gone, and a button to stop. */
    private static final class Progress extends JFrame
    {
        private static final long serialVersionUID = 1L;
        private final JProgressBar bar = new JProgressBar( 0, 100 );
        private volatile boolean cancelled;
        private int shown = -1;

        Progress( final String file, final String to )
        {
            super( "Mandando para " + to );
            setDefaultCloseOperation( DO_NOTHING_ON_CLOSE );
            bar.setStringPainted( true );
            bar.setString( "na fila" );
            bar.setPreferredSize( new Dimension( 320, 22 ) );
            final JButton cancel = new JButton( "Cancelar" );
            cancel.addActionListener( e ->
            {
                cancelled = true;
                cancel.setEnabled( false );
            } );
            final JPanel panel = new JPanel( new BorderLayout( 8, 8 ) );
            panel.setBorder( BorderFactory.createEmptyBorder( 12, 14, 12, 14 ) );
            final JLabel name = new JLabel( );
            name.putClientProperty( "html.disable", Boolean.TRUE );
            name.setText( file.length( ) > 60 ? file.substring( 0, 57 ) + "..." : file );
            panel.add( name, BorderLayout.NORTH );
            panel.add( bar, BorderLayout.CENTER );
            panel.add( cancel, BorderLayout.EAST );
            add( panel );
            pack( );
            setResizable( false );
            setLocationRelativeTo( null );
            setFocusableWindowState( false );
            setVisible( true );
        }

        /** Called while it is sent; stops it by failing when it was cancelled. */
        void sent( final long bytes, final long total ) throws IOException
        {
            if( cancelled )
            {
                throw new IOException( "cancelled" );
            }
            final int percent = (int)( bytes * 100 / total );
            if( percent != shown )
            {
                shown = percent;
                SwingUtilities.invokeLater( ( ) ->
                {
                    bar.setValue( percent );
                    bar.setString( percent >= 100 ? "terminando..." : percent + "%" );
                } );
            }
        }
    }

    // ---------------------------------------------------------------- receiving

    /** The server has a file for this computer. Returns at once; the file comes by itself. */
    static String offered( final ServerLink link, final NotifyConfig config, final String from, final String description )
    {
        final String id;
        final String name;
        final long size;
        final String sha256;
        final boolean copied;
        final byte[ ] key;
        try
        {
            final JsonObject json = JsonParser.parseString( description ).getAsJsonObject( );
            id = json.get( "id" ).getAsString( );
            if( json.has( "cifra" ) )
            {
                // Encrypted by the other computer: the name and the key only open here, with the key of who sent it
                final JsonObject about = JsonParser.parseString( link.e2e( ).open( from, json.get( "cifra" ).getAsString( ), "arquivo" ) ).getAsJsonObject( );
                name = safeName( about.get( "nome" ).getAsString( ) );
                key = java.util.Base64.getDecoder( ).decode( about.get( "chave" ).getAsString( ) );
            }
            else
            {
                name = safeName( json.get( "nome" ).getAsString( ) );
                key = null;
            }
            size = json.get( "tamanho" ).getAsLong( );
            sha256 = json.get( "sha256" ).getAsString( );
            copied = json.has( "uso" ) && "colar".equals( json.get( "uso" ).getAsString( ) );
        }
        catch( final GeneralSecurityException e )
        {
            log.log( Level.WARNING, "A file from " + from + " came with a key that is not the one known here: refused", e );
            return "Não confiei no arquivo que veio de " + from + ": a chave de lá não confere.";
        }
        catch( final RuntimeException e )
        {
            return "Pedido inválido.";
        }
        if( !id.matches( "[0-9a-f]{32}" ) )
        {
            return "Pedido inválido.";
        }
        final Boolean before = RECEIVED.putIfAbsent( id, false );
        if( before != null && !before )
        {
            return "ok"; // coming
        }
        RECEIVER.execute( ( ) ->
        {
            if( before != null )
            {
                link.fileDone( id, true ); // it is here: the server did not hear it the first time
                return;
            }
            if( !config.getBoolean( "arquivos.receber", true ) )
            {
                link.fileDone( id, false );
                RECEIVED.remove( id );
                if( copied )
                {
                    arrival( id ).completeExceptionally( new IOException( "Este computador está configurado para não receber arquivos." ) );
                }
                return;
            }
            try
            {
                final Path pasted = folder( config ).resolve( COPIED );
                if( copied )
                {
                    cleanCopied( pasted );
                }
                final Path saved = receive( link, copied ? pasted.resolve( id ) : folder( config ), id, name, size, sha256, key );
                RECEIVED.put( id, true );
                if( copied )
                {
                    arrival( id ).complete( saved );
                }
                link.fileDone( id, true );
                if( !copied || !( RemoteHost.isBeingSeen( ) || RemoteViewer.isAnyOpen( ) ) )
                {
                    announce( from, saved, size ); // what is being pasted needs no news
                }
            }
            catch( final IOException | GeneralSecurityException | RuntimeException e )
            {
                log.log( Level.WARNING, "File not received, the server will offer it again", e );
                RECEIVED.remove( id );
            }
            catch( final InterruptedException e )
            {
                Thread.currentThread( ).interrupt( );
            }
        } );
        return "ok";
    }

    /** What was copied and pasted some days ago is not needed any more. */
    private static void cleanCopied( final Path folder )
    {
        final File[ ] each = folder.toFile( ).listFiles( file -> file.isDirectory( ) && file.getName( ).matches( "[0-9a-f]{32}" )
                && System.currentTimeMillis( ) - file.lastModified( ) > KEEP_COPIED_MILLIS );
        for( final File old : each == null ? new File[ 0 ] : each )
        {
            final File[ ] inside = old.listFiles( );
            for( final File file : inside == null ? new File[ 0 ] : inside )
            {
                file.delete( );
            }
            old.delete( );
        }
    }

    static Path folder( final NotifyConfig config )
    {
        final String chosen = config.get( "arquivos.pasta", "" );
        return chosen.isEmpty( ) ? Path.of( System.getProperty( "user.home" ), "Downloads", "Aizen" ) : Path.of( chosen );
    }

    /** @param key of the file, when the other computer encrypted it (end to end); null when it came as it is */
    static Path receive( final ServerLink link, final Path folder, final String id, final String name, final long size, final String sha256,
                         final byte[ ] key ) throws IOException, InterruptedException, GeneralSecurityException
    {
        Files.createDirectories( folder );
        if( Files.getFileStore( folder ).getUsableSpace( ) - size < KEEP_FREE )
        {
            throw new IOException( "not enough free space for " + size + " bytes" );
        }
        final Path partial = folder.resolve( "." + id + ".parte" );
        final Path opened = folder.resolve( "." + id + ".aberto" );
        try
        {
            link.downloadFile( id, partial );
            if( Files.size( partial ) != size || !Updater.sha256( partial ).equalsIgnoreCase( sha256 ) )
            {
                throw new IOException( "the file did not arrive whole" );
            }
            Path arrived = partial;
            if( key != null )
            {
                E2E.openFile( partial, opened, key ); // a single changed byte and nothing opens
                arrived = opened;
            }
            markAsForeign( arrived );
            return keep( arrived, folder, name );
        }
        finally
        {
            Files.deleteIfExists( partial );
            Files.deleteIfExists( opened );
        }
    }

    /** Never over another file: "foto.jpg", "foto (1).jpg"... */
    private static Path keep( final Path partial, final Path folder, final String name ) throws IOException
    {
        final int dot = name.lastIndexOf( '.' );
        final String base = dot > 0 ? name.substring( 0, dot ) : name;
        final String extension = dot > 0 ? name.substring( dot ) : "";
        for( int i = 0; i < 1000; i++ )
        {
            final Path target = folder.resolve( i == 0 ? name : base + " (" + i + ")" + extension );
            if( Files.exists( target ) )
            {
                continue;
            }
            try
            {
                return Files.move( partial, target );
            }
            catch( final FileAlreadyExistsException e )
            {
                // somebody made it just now: the next number
            }
        }
        throw new IOException( "too many files called " + name );
    }

    /** What browsers do with downloads: Windows then warns before running it. */
    private static void markAsForeign( final Path file )
    {
        // The older API: Path does not take the ":"
        try( FileOutputStream out = new FileOutputStream( file + ":Zone.Identifier" ) )
        {
            out.write( "[ZoneTransfer]\r\nZoneId=3\r\n".getBytes( StandardCharsets.US_ASCII ) );
        }
        catch( final IOException e )
        {
            log.log( Level.INFO, "Not marked as coming from outside: {0}", e.toString( ) );
        }
    }

    /** Only a name, and only one that Windows accepts: never a way to another folder. */
    static String safeName( final String name )
    {
        String clean = name.replaceAll( ".*[\\\\/]", "" ).replaceAll( "[\\x00-\\x1f\\x7f<>:\"|?*\\u202a-\\u202e\\u2066-\\u2069]", "_" )
                           .replaceAll( "[. ]+$", "" ).strip( );
        if( clean.isEmpty( ) )
        {
            return "arquivo";
        }
        if( clean.toUpperCase( Locale.ROOT ).matches( "(CON|PRN|AUX|NUL|COM\\d|LPT\\d)(\\..*)?" ) )
        {
            clean = "_" + clean;
        }
        return clean.length( ) > 160 ? clean.substring( clean.length( ) - 160 ) : clean;
    }

    private static void announce( final String from, final Path file, final long size )
    {
        final NotificationCenter center = NotifyService.center( );
        if( center == null )
        {
            return;
        }
        final String who = PANEL.equals( from ) ? "Do painel" : "De " + from;
        center.post( new Notification( "mensagem", file.getFileName( ).toString( ), who + ", " + readable( size ), ( ) ->
        {
            try
            {
                Desktop.getDesktop( ).open( file.getParent( ).toFile( ) );
            }
            catch( final IOException | RuntimeException e )
            {
                log.log( Level.WARNING, "Could not open the folder", e );
            }
        }, 20, "receber-arquivo" ) );
        Companion.react( "feliz" );
    }

    private static String readable( final long bytes )
    {
        return bytes < 1_000_000 ? Math.max( 1, bytes / 1000 ) + " KB" : String.format( Locale.forLanguageTag( "pt-BR" ), "%.1f MB", bytes / 1e6 );
    }
}
