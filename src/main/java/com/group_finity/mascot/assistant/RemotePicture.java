package com.group_finity.mascot.assistant;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import com.google.gson.JsonObject;

/** The picture of the other computer in {@link RemoteViewer}, and the mouse over it. */
final class RemotePicture extends JComponent
{
    private static final long serialVersionUID = 1L;

    private final RemoteViewer viewer;
    private final Object lock = new Object( );
    private transient BufferedImage image;
    private volatile String notice = "";
    private final JButton again = new JButton( "Conectar de novo" );
    private transient Point lastMove;
    private double wheel;
    /** At most one movement for each 12 ms: the last place. */
    private final Timer moves = new Timer( 12, e -> sendMove( ) );

    RemotePicture( final RemoteViewer viewer )
    {
        this.viewer = viewer;
        setFocusable( true );
        setFocusTraversalKeysEnabled( false );
        setLayout( null );
        again.setVisible( false );
        again.addActionListener( e -> viewer.startOver( ) );
        add( again );
        final Mouse mouse = new Mouse( );
        addMouseListener( mouse );
        addMouseMotionListener( mouse );
        addMouseWheelListener( mouse );
        addKeyListener( new KeyAdapter( )
        {
            // The keys go through RemoteKeyboard; here they only must not open this window's menu (Alt)
            @Override
            public void keyPressed( final KeyEvent e )
            {
                e.consume( );
            }

            @Override
            public void keyReleased( final KeyEvent e )
            {
                e.consume( );
            }
        } );
        moves.start( );
    }

    void stop( )
    {
        moves.stop( );
    }

    // ---------------------------------------------------------------- mouse

    private void sendMove( )
    {
        if( lastMove != null )
        {
            viewer.send( at( RemoteViewer.message( "m" ), lastMove ) );
            lastMove = null;
        }
    }

    private final class Mouse extends MouseAdapter
    {
        @Override
        public void mousePressed( final MouseEvent e )
        {
            requestFocusInWindow( );
            button( e, true );
        }

        @Override
        public void mouseReleased( final MouseEvent e )
        {
            button( e, false );
        }

        @Override
        public void mouseDragged( final MouseEvent e )
        {
            mouseMoved( e );
        }

        @Override
        public void mouseMoved( final MouseEvent e )
        {
            viewer.mouseAt( SwingUtilities.convertPoint( RemotePicture.this, e.getPoint( ), getRootPane( ) ).y );
            if( viewer.isControlling( ) && image != null )
            {
                lastMove = e.getPoint( );
            }
        }

        @Override
        public void mouseWheelMoved( final MouseWheelEvent e )
        {
            if( !viewer.isControlling( ) )
            {
                viewer.scroll( ).dispatchEvent( SwingUtilities.convertMouseEvent( RemotePicture.this, e, viewer.scroll( ) ) );
                return;
            }
            wheel -= e.getPreciseWheelRotation( ) * 120;
            final int amount = (int)wheel;
            wheel -= amount;
            if( amount != 0 )
            {
                final JsonObject message = RemoteViewer.message( "w" );
                message.addProperty( "x", e.isShiftDown( ) ? -amount : 0 );
                message.addProperty( "y", e.isShiftDown( ) ? 0 : amount );
                viewer.send( message );
            }
        }

        private void button( final MouseEvent e, final boolean down )
        {
            if( !viewer.isControlling( ) || image == null || e.getButton( ) < 1 || e.getButton( ) > 3 )
            {
                return;
            }
            lastMove = null;
            if( down && e.getButton( ) == MouseEvent.BUTTON3 )
            {
                viewer.beforeMenu( );
            }
            final JsonObject message = at( RemoteViewer.message( "b" ), e.getPoint( ) );
            message.addProperty( "b", e.getButton( ) - 1 );
            message.addProperty( "d", down );
            viewer.send( message );
        }
    }

    private JsonObject at( final JsonObject message, final Point point )
    {
        final Rectangle area = area( );
        message.addProperty( "x", inside( ( point.x - area.x ) / (double)area.width ) );
        message.addProperty( "y", inside( ( point.y - area.y ) / (double)area.height ) );
        return message;
    }

    private static double inside( final double value )
    {
        return Math.round( Math.max( 0, Math.min( 1, value ) ) * 1e5 ) / 1e5;
    }

    // ---------------------------------------------------------------- picture

    /** Where the picture is in this component. */
    private Rectangle area( )
    {
        final Dimension size = realSize( );
        if( viewer.isFitting( ) )
        {
            final double scale = Math.min( getWidth( ) / (double)size.width, getHeight( ) / (double)size.height );
            size.setSize( Math.max( 1, (int)( size.width * scale ) ), Math.max( 1, (int)( size.height * scale ) ) );
        }
        return new Rectangle( Math.max( 0, ( getWidth( ) - size.width ) / 2 ), Math.max( 0, ( getHeight( ) - size.height ) / 2 ), size.width, size.height );
    }

    /** A copy of what is shown, for a print; null before the first picture. */
    BufferedImage copy( )
    {
        synchronized( lock )
        {
            if( image == null )
            {
                return null;
            }
            final BufferedImage copy = new BufferedImage( image.getWidth( ), image.getHeight( ), BufferedImage.TYPE_INT_RGB );
            copy.getRaster( ).setRect( image.getRaster( ) );
            return copy;
        }
    }

    /** In the units of the window: with Windows at 150%, one pixel is 2/3 of a unit. */
    private Dimension realSize( )
    {
        synchronized( lock )
        {
            if( image == null )
            {
                return new Dimension( 16, 9 );
            }
            final double zoom = getGraphicsConfiguration( ) == null ? 1 : getGraphicsConfiguration( ).getDefaultTransform( ).getScaleX( );
            return new Dimension( (int)Math.ceil( image.getWidth( ) / zoom ), (int)Math.ceil( image.getHeight( ) / zoom ) );
        }
    }

    @Override
    public Dimension getPreferredSize( )
    {
        return viewer.isFitting( ) ? new Dimension( 1, 1 ) : realSize( );
    }

    /**
     * The pieces that changed: u16 width, height, pieces; each: u16 x, y, w, h, u32 bytes, the JPEG.
     * Not in the Swing thread.
     */
    void draw( final ByteBuffer frame )
    {
        final int width = Short.toUnsignedInt( frame.getShort( ) );
        final int height = Short.toUnsignedInt( frame.getShort( ) );
        final int count = Short.toUnsignedInt( frame.getShort( ) );
        final List<Rectangle> places = new ArrayList<>( );
        final List<byte[ ]> jpegs = new ArrayList<>( );
        for( int i = 0; i < count; i++ )
        {
            places.add( new Rectangle( Short.toUnsignedInt( frame.getShort( ) ), Short.toUnsignedInt( frame.getShort( ) ),
                                       Short.toUnsignedInt( frame.getShort( ) ), Short.toUnsignedInt( frame.getShort( ) ) ) );
            final int size = frame.getInt( );
            if( size < 0 || size > frame.remaining( ) )
            {
                throw new IllegalArgumentException( "broken frame" );
            }
            final byte[ ] jpeg = new byte[ size ];
            frame.get( jpeg );
            jpegs.add( jpeg );
        }
        final BufferedImage[ ] pieces = new BufferedImage[ count ];
        IntStream.range( 0, count ).parallel( ).forEach( i -> pieces[ i ] = read( jpegs.get( i ) ) );

        final boolean changed;
        final Rectangle dirty = new Rectangle( -1, -1 );
        synchronized( lock )
        {
            changed = image == null || image.getWidth( ) != width || image.getHeight( ) != height;
            if( changed )
            {
                image = new BufferedImage( Math.max( 1, width ), Math.max( 1, height ), BufferedImage.TYPE_INT_RGB );
            }
            final Graphics2D g = image.createGraphics( );
            for( int i = 0; i < count; i++ )
            {
                g.drawImage( pieces[ i ], places.get( i ).x, places.get( i ).y, null );
                dirty.add( places.get( i ) );
            }
            g.dispose( );
        }
        SwingUtilities.invokeLater( ( ) ->
        {
            if( !notice.isEmpty( ) )
            {
                notice( "", false );
                requestFocusInWindow( );
            }
            if( changed )
            {
                revalidate( );
                repaint( );
                return;
            }
            final Rectangle area = area( );
            final double scale = area.width / (double)width;
            repaint( area.x + (int)( dirty.x * scale ) - 2, area.y + (int)( dirty.y * scale ) - 2,
                     (int)( dirty.width * scale ) + 5, (int)( dirty.height * scale ) + 5 );
        } );
    }

    private static BufferedImage read( final byte[ ] jpeg )
    {
        try
        {
            final BufferedImage image = ImageIO.read( new ByteArrayInputStream( jpeg ) );
            if( image == null )
            {
                throw new IOException( "not a picture" );
            }
            return image;
        }
        catch( final IOException e )
        {
            throw new UncheckedIOException( e );
        }
    }

    /** Words over the picture ("" = none). Any thread. */
    void notice( final String text, final boolean canTryAgain )
    {
        notice = text;
        SwingUtilities.invokeLater( ( ) ->
        {
            again.setVisible( canTryAgain && !text.isEmpty( ) );
            repaint( );
        } );
    }

    @Override
    protected void paintComponent( final Graphics graphics )
    {
        final Graphics2D g = (Graphics2D)graphics.create( );
        g.setColor( Color.BLACK );
        g.fillRect( 0, 0, getWidth( ), getHeight( ) );
        final Rectangle area = area( );
        synchronized( lock )
        {
            if( image != null )
            {
                g.setRenderingHint( RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR );
                g.drawImage( image, area.x, area.y, area.width, area.height, null );
            }
        }
        if( !notice.isEmpty( ) )
        {
            paintNotice( g );
        }
        g.dispose( );
    }

    private void paintNotice( final Graphics2D g )
    {
        final Rectangle shown = getVisibleRect( );
        g.setColor( new Color( 0, 0, 0, 190 ) );
        g.fill( shown );
        g.setColor( Color.WHITE );
        g.setRenderingHint( RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON );
        g.setFont( new Font( "Segoe UI", Font.PLAIN, 17 ) );
        final List<String> lines = wrap( notice, g.getFontMetrics( ), Math.min( 560, shown.width - 60 ) );
        int y = shown.y + shown.height / 2 - lines.size( ) * 12;
        for( final String line : lines )
        {
            g.drawString( line, shown.x + ( shown.width - g.getFontMetrics( ).stringWidth( line ) ) / 2, y );
            y += 24;
        }
        final Dimension size = again.getPreferredSize( );
        again.setBounds( shown.x + ( shown.width - size.width ) / 2, y, size.width, size.height );
    }

    private static List<String> wrap( final String text, final FontMetrics metrics, final int width )
    {
        final List<String> lines = new ArrayList<>( );
        String line = "";
        for( final String word : text.split( "\\s+" ) )
        {
            final String longer = line.isEmpty( ) ? word : line + " " + word;
            if( !line.isEmpty( ) && metrics.stringWidth( longer ) > width )
            {
                lines.add( line );
                line = word;
            }
            else
            {
                line = longer;
            }
        }
        lines.add( line );
        return lines;
    }
}
