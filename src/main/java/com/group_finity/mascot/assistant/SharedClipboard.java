package com.group_finity.mascot.assistant;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.imageio.ImageIO;

/** The clipboard of this computer, read and written for the remote screen: files, text or a picture. */
final class SharedClipboard
{
    private static final Logger log = Logger.getLogger( SharedClipboard.class.getName( ) );

    private static final int MAX_TEXT = 400_000;
    /** In base64, inside one message (the hub takes up to 10 MB). */
    private static final int MAX_PICTURE = 9_000_000;

    /** What was copied: only one of them; nothing known is all null. */
    record Content( List<File> files, String text, String picture )
    {
        static final Content NOTHING = new Content( null, null, null );
    }

    private SharedClipboard( )
    {
    }

    /** Changes every time that something is copied on this computer. */
    static int sequence( )
    {
        return RemoteInput.Win.INSTANCE.GetClipboardSequenceNumber( );
    }

    @SuppressWarnings( "unchecked" )
    static Content read( )
    {
        for( int attempt = 0; attempt < 6; attempt++ )
        {
            try
            {
                final Clipboard clipboard = Toolkit.getDefaultToolkit( ).getSystemClipboard( );
                if( clipboard.isDataFlavorAvailable( DataFlavor.javaFileListFlavor ) )
                {
                    return new Content( List.copyOf( (List<File>)clipboard.getData( DataFlavor.javaFileListFlavor ) ), null, null );
                }
                if( clipboard.isDataFlavorAvailable( DataFlavor.stringFlavor ) )
                {
                    final String text = String.valueOf( clipboard.getData( DataFlavor.stringFlavor ) );
                    return text.isEmpty( ) || text.length( ) > MAX_TEXT ? Content.NOTHING : new Content( null, text, null );
                }
                if( clipboard.isDataFlavorAvailable( DataFlavor.imageFlavor ) )
                {
                    return new Content( null, null, encode( (Image)clipboard.getData( DataFlavor.imageFlavor ) ) );
                }
                return Content.NOTHING;
            }
            catch( final IllegalStateException | IOException | UnsupportedFlavorException e ) // another program is using it
            {
                log.log( Level.FINE, "Clipboard not read", e );
                pause( );
            }
        }
        return Content.NOTHING;
    }

    static boolean putText( final String text )
    {
        return put( new StringSelection( text ) );
    }

    static boolean putFiles( final List<File> files )
    {
        return put( new Single( DataFlavor.javaFileListFlavor, files ) );
    }

    /** @param picture as read() gives it */
    static boolean putPicture( final String picture )
    {
        try
        {
            final BufferedImage image = ImageIO.read( new ByteArrayInputStream( Base64.getDecoder( ).decode( picture ) ) );
            return image != null && put( new Single( DataFlavor.imageFlavor, plain( image ) ) );
        }
        catch( final IOException | IllegalArgumentException e )
        {
            log.log( Level.FINE, "Bad picture", e );
            return false;
        }
    }

    private static boolean put( final Transferable content )
    {
        for( int attempt = 0; attempt < 8; attempt++ )
        {
            try
            {
                Toolkit.getDefaultToolkit( ).getSystemClipboard( ).setContents( content, null );
                return true;
            }
            catch( final IllegalStateException e ) // another program is using it
            {
                pause( );
            }
        }
        return false;
    }

    private static void pause( )
    {
        try
        {
            Thread.sleep( 40 );
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
        }
    }

    /** Without transparency, which many programs paste as black. */
    private static BufferedImage plain( final Image image )
    {
        final BufferedImage plain = new BufferedImage( image.getWidth( null ), image.getHeight( null ), BufferedImage.TYPE_INT_RGB );
        final Graphics2D g = plain.createGraphics( );
        g.drawImage( image, 0, 0, Color.WHITE, null );
        g.dispose( );
        return plain;
    }

    /** PNG, or JPEG when that gets too big; null if not even so. */
    private static String encode( final Image image ) throws IOException
    {
        if( image.getWidth( null ) <= 0 || image.getHeight( null ) <= 0 )
        {
            return null;
        }
        final BufferedImage plain = plain( image );
        for( final String format : List.of( "png", "jpg" ) )
        {
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream( );
            ImageIO.write( plain, format, bytes );
            if( bytes.size( ) / 3 * 4 < MAX_PICTURE )
            {
                return Base64.getEncoder( ).encodeToString( bytes.toByteArray( ) );
            }
        }
        return null;
    }

    private record Single( DataFlavor flavor, Object data ) implements Transferable
    {
        @Override
        public DataFlavor[ ] getTransferDataFlavors( )
        {
            return new DataFlavor[ ] { flavor };
        }

        @Override
        public boolean isDataFlavorSupported( final DataFlavor other )
        {
            return flavor.equals( other );
        }

        @Override
        public Object getTransferData( final DataFlavor other ) throws UnsupportedFlavorException
        {
            if( !flavor.equals( other ) )
            {
                throw new UnsupportedFlavorException( other );
            }
            return data;
        }
    }
}
