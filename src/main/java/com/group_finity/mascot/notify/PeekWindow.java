package com.group_finity.mascot.notify;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.MouseInfo;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * The mascot peeking in from the right edge of the screen, half way down, on top of
 * every other window, with a speech bubble. It never takes the keyboard focus.
 * Must be used on the Swing event thread.
 */
final class PeekWindow extends JWindow
{
    private static final long serialVersionUID = 1L;
    private static final Logger log = Logger.getLogger( PeekWindow.class.getName( ) );

    private static final int ANIMATION_MS = 280;
    private static final int FRAME_MS = 15;
    /** Part of the mascot's drawn body that is on screen; the rest is behind the screen edge. */
    private static final double VISIBLE_PART = 0.6;
    /** The mascot is shown a bit bigger than on the desktop, to catch the eye. */
    private static final double MASCOT_ZOOM = 1.5;

    private final transient BufferedImage mascot;
    private final transient BufferedImage bubble;
    private final int mascotY;
    private final int bubbleY;
    private final transient Runnable onClick;
    private final transient Runnable onClosed;
    private final Timer lifeTimer;

    private Timer animation;
    private double progress; // 0 = hidden, 1 = fully in
    private boolean closing;

    PeekWindow( final BufferedImage mascotImage, final Notification notification, final int waiting, final Runnable onClosed )
    {
        this.onClick = notification.onClick( );
        this.onClosed = onClosed;

        final double scale = Math.max( 1.0, Toolkit.getDefaultToolkit( ).getScreenResolution( ) / 96.0 );
        this.mascot = scaleImage( trimTransparentBorder( mascotImage ), scale * MASCOT_ZOOM );
        this.bubble = renderBubble( notification, waiting, scale );

        final int visibleMascot = (int)Math.round( mascot.getWidth( ) * VISIBLE_PART );
        final int width = bubble.getWidth( ) + visibleMascot;
        final int height = Math.max( mascot.getHeight( ), bubble.getHeight( ) );
        this.mascotY = ( height - mascot.getHeight( ) ) / 2;
        // Put the bubble's tail next to the mascot's head
        final int headY = mascotY + (int)( mascot.getHeight( ) * 0.35 );
        this.bubbleY = Math.max( 0, Math.min( height - bubble.getHeight( ), headY - bubble.getHeight( ) / 2 ) );

        final Rectangle screen = currentScreen( );
        setBounds( screen.x + screen.width - width, screen.y + ( screen.height - height ) / 2, width, height );

        setBackground( new Color( 0, 0, 0, 0 ) );
        setAlwaysOnTop( true );
        setFocusableWindowState( false );
        setType( Type.POPUP );

        final JPanel panel = new JPanel( )
        {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent( final Graphics g )
            {
                paintPeek( (Graphics2D)g );
            }
        };
        panel.setOpaque( false );
        panel.setCursor( Cursor.getPredefinedCursor( Cursor.HAND_CURSOR ) );
        panel.addMouseListener( new MouseAdapter( )
        {
            @Override
            public void mouseClicked( final MouseEvent e )
            {
                if( SwingUtilities.isLeftMouseButton( e ) && onClick != null )
                {
                    try
                    {
                        onClick.run( );
                    }
                    catch( final RuntimeException ex )
                    {
                        log.log( Level.WARNING, "Notification click action failed", ex );
                    }
                }
                close( );
            }

            @Override
            public void mouseEntered( final MouseEvent e )
            {
                lifeTimer.stop( ); // keep it while the user is reading
            }

            @Override
            public void mouseExited( final MouseEvent e )
            {
                if( !closing )
                {
                    lifeTimer.restart( );
                }
            }
        } );
        setContentPane( panel );

        lifeTimer = new Timer( notification.seconds( ) * 1000, e -> close( ) );
        lifeTimer.setRepeats( false );
    }

    /**
     * Screen height for the feet of the real shimeji when it takes the place of the
     * peeking one: its middle (a shimeji is about 128 pixels tall) where the peeking one's is.
     */
    int mascotFeetY( )
    {
        return getY( ) + mascotY + mascot.getHeight( ) / 2 + 64;
    }

    /** A point inside the screen this window is on, just left of its right edge. */
    int insideScreenX( )
    {
        return getX( ) + getWidth( ) - 2;
    }

    void showAnimated( )
    {
        setVisible( true );
        toFront( );
        animateTo( 1, lifeTimer::start );
    }

    void close( )
    {
        if( closing )
        {
            return;
        }
        closing = true;
        lifeTimer.stop( );
        animateTo( 0, ( ) ->
        {
            dispose( );
            onClosed.run( );
        } );
    }

    private void animateTo( final double target, final Runnable done )
    {
        if( animation != null )
        {
            animation.stop( );
        }
        final double step = (double)FRAME_MS / ANIMATION_MS * Math.signum( target - progress );
        animation = new Timer( FRAME_MS, null );
        animation.addActionListener( e ->
        {
            progress += step;
            if( ( step >= 0 && progress >= target ) || ( step < 0 && progress <= target ) )
            {
                progress = target;
                animation.stop( );
                done.run( );
            }
            repaint( );
        } );
        animation.start( );
    }

    private void paintPeek( final Graphics2D g )
    {
        // ease-out: fast at first, gentle at the end
        final double eased = 1 - Math.pow( 1 - progress, 3 );
        final int offset = (int)Math.round( ( 1 - eased ) * getWidth( ) );
        g.setRenderingHint( RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR );
        g.drawImage( bubble, offset, bubbleY, null );
        g.drawImage( mascot, bubble.getWidth( ) + offset, mascotY, null );
    }

    private static Rectangle currentScreen( )
    {
        // The screen the user is looking at is most likely the one with the mouse on it
        final PointerInfo pointer = MouseInfo.getPointerInfo( );
        final GraphicsConfiguration config = pointer != null ? pointer.getDevice( ).getDefaultConfiguration( )
                                                             : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment( ).getDefaultScreenDevice( ).getDefaultConfiguration( );
        final Rectangle bounds = config.getBounds( );
        final java.awt.Insets insets = Toolkit.getDefaultToolkit( ).getScreenInsets( config );
        return new Rectangle( bounds.x + insets.left, bounds.y + insets.top,
                              bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom );
    }

    /** Crops the empty (fully transparent) margins, so only the drawn mascot is measured and shown. */
    static BufferedImage trimTransparentBorder( final BufferedImage source )
    {
        int minX = source.getWidth( ), minY = source.getHeight( ), maxX = -1, maxY = -1;
        for( int y = 0; y < source.getHeight( ); y++ )
        {
            for( int x = 0; x < source.getWidth( ); x++ )
            {
                if( ( source.getRGB( x, y ) >>> 24 ) > 16 )
                {
                    minX = Math.min( minX, x );
                    maxX = Math.max( maxX, x );
                    minY = Math.min( minY, y );
                    maxY = Math.max( maxY, y );
                }
            }
        }
        if( maxX < 0 )
        {
            return source; // fully transparent image, nothing to trim
        }
        return source.getSubimage( minX, minY, maxX - minX + 1, maxY - minY + 1 );
    }

    static BufferedImage scaleImage( final BufferedImage source, final double scale )
    {
        final int w = (int)Math.round( source.getWidth( ) * scale );
        final int h = (int)Math.round( source.getHeight( ) * scale );
        final BufferedImage scaled = new BufferedImage( w, h, BufferedImage.TYPE_INT_ARGB );
        final Graphics2D g = scaled.createGraphics( );
        g.setRenderingHint( RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR );
        g.drawImage( source, 0, 0, w, h, null );
        g.dispose( );
        return scaled;
    }

    private static BufferedImage renderBubble( final Notification n, final int waiting, final double scale )
    {
        return renderBubble( n, waiting, scale, true );
    }

    /**
     * The speech bubble as a picture.
     * @param tailRight true = the tail points right (the speaker is on the right), false = left
     */
    static BufferedImage renderBubble( final Notification n, final int waiting, final double scale, final boolean tailRight )
    {
        final int padding = (int)Math.round( 14 * scale );
        final int tail = (int)Math.round( 14 * scale );
        final int maxTextWidth = (int)Math.round( 320 * scale );
        final int fontSize = (int)Math.round( 13 * scale );

        final StringBuilder html = new StringBuilder( );
        html.append( "<b style='font-size:" ).append( fontSize + 2 ).append( "pt'>" ).append( escape( n.title( ) ) ).append( "</b>" );
        if( !n.message( ).isEmpty( ) )
        {
            html.append( "<br>" ).append( escape( n.message( ) ).replace( "\n", "<br>" ) );
        }
        String footer = n.onClick( ) != null ? "Clique para abrir" : "Clique para fechar";
        if( waiting > 0 )
        {
            footer += waiting == 1 ? " • mais 1 aviso" : " • mais " + waiting + " avisos";
        }
        html.append( "<br><span style='color:#777777;font-size:" ).append( Math.max( 8, fontSize - 3 ) ).append( "pt'>" )
            .append( footer ).append( "</span>" );

        final JLabel label = new JLabel( "<html>" + html + "</html>" );
        label.setFont( new Font( "Segoe UI", Font.PLAIN, fontSize ) );
        label.setForeground( new Color( 0x22, 0x22, 0x22 ) );
        if( label.getPreferredSize( ).width > maxTextWidth )
        {
            label.setText( "<html><div style='width:" + maxTextWidth + "px'>" + html + "</div></html>" );
        }
        label.setSize( label.getPreferredSize( ) );

        final int boxW = label.getWidth( ) + padding * 2;
        final int boxH = label.getHeight( ) + padding * 2;
        final float stroke = (float)( 1.5 * scale );
        final int margin = (int)Math.ceil( stroke );
        final BufferedImage image = new BufferedImage( boxW + tail + margin * 2, boxH + margin * 2, BufferedImage.TYPE_INT_ARGB );
        final Graphics2D g = image.createGraphics( );
        g.setRenderingHint( RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON );
        g.setRenderingHint( RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB );
        g.translate( margin, margin );

        // Rounded box plus a tail pointing at the speaker
        final double arc = 20 * scale;
        final double boxX = tailRight ? 0 : tail;
        final Path2D shape = new Path2D.Double( new RoundRectangle2D.Double( boxX, 0, boxW, boxH, arc, arc ) );
        final double tailY = boxH / 2.0;
        final Path2D tailShape = new Path2D.Double( );
        if( tailRight )
        {
            tailShape.moveTo( boxW - stroke, tailY - tail * 0.7 );
            tailShape.lineTo( boxW + tail, tailY );
            tailShape.lineTo( boxW - stroke, tailY + tail * 0.7 );
        }
        else
        {
            tailShape.moveTo( tail + stroke, tailY - tail * 0.7 );
            tailShape.lineTo( 0, tailY );
            tailShape.lineTo( tail + stroke, tailY + tail * 0.7 );
        }
        tailShape.closePath( );
        final java.awt.geom.Area outline = new java.awt.geom.Area( shape );
        outline.add( new java.awt.geom.Area( tailShape ) );

        g.setColor( new Color( 255, 255, 255, 248 ) );
        g.fill( outline );
        g.setColor( new Color( 0x44, 0x44, 0x44 ) );
        g.setStroke( new BasicStroke( stroke ) );
        g.draw( outline );

        g.translate( boxX + padding, padding );
        label.paint( g );
        g.dispose( );
        return image;
    }

    private static String escape( final String text )
    {
        return text.replace( "&", "&amp;" ).replace( "<", "&lt;" ).replace( ">", "&gt;" );
    }
}
