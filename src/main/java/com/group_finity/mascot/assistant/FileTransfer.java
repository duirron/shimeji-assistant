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
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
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
        send( link, to, List.of( dialog.getFiles( ) ), text -> Assistant.say( text, null ) );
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
        try
        {
            final JsonObject json = JsonParser.parseString( description ).getAsJsonObject( );
            id = json.get( "id" ).getAsString( );
            name = safeName( json.get( "nome" ).getAsString( ) );
            size = json.get( "tamanho" ).getAsLong( );
            sha256 = json.get( "sha256" ).getAsString( );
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
                return;
            }
            try
            {
                final Path saved = receive( link, folder( config ), id, name, size, sha256 );
                RECEIVED.put( id, true );
                link.fileDone( id, true );
                announce( from, saved, size );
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

    static Path folder( final NotifyConfig config )
    {
        final String chosen = config.get( "arquivos.pasta", "" );
        return chosen.isEmpty( ) ? Path.of( System.getProperty( "user.home" ), "Downloads", "Aizen" ) : Path.of( chosen );
    }

    static Path receive( final ServerLink link, final Path folder, final String id, final String name, final long size, final String sha256 )
            throws IOException, InterruptedException, GeneralSecurityException
    {
        Files.createDirectories( folder );
        if( Files.getFileStore( folder ).getUsableSpace( ) - size < KEEP_FREE )
        {
            throw new IOException( "not enough free space for " + size + " bytes" );
        }
        final Path partial = folder.resolve( "." + id + ".parte" );
        try
        {
            link.downloadFile( id, partial );
            if( Files.size( partial ) != size || !Updater.sha256( partial ).equalsIgnoreCase( sha256 ) )
            {
                throw new IOException( "the file did not arrive whole" );
            }
            markAsForeign( partial );
            return keep( partial, folder, name );
        }
        finally
        {
            Files.deleteIfExists( partial );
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
        final String who = PANEL.equals( from ) ? "do painel" : "de " + from;
        center.post( new Notification( "mensagem", "Chegou um arquivo " + who + ".", file.getFileName( ) + " (" + readable( size ) + ")\n(clique para abrir a pasta)", ( ) ->
        {
            try
            {
                Desktop.getDesktop( ).open( file.getParent( ).toFile( ) );
            }
            catch( final IOException | RuntimeException e )
            {
                log.log( Level.WARNING, "Could not open the folder", e );
            }
        }, 20 ) );
        Companion.react( "feliz" );
    }

    private static String readable( final long bytes )
    {
        return bytes < 1_000_000 ? Math.max( 1, bytes / 1000 ) + " KB" : String.format( Locale.forLanguageTag( "pt-BR" ), "%.1f MB", bytes / 1e6 );
    }
}
