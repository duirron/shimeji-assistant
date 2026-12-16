package com.group_finity.mascot.notify;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * A speech bubble next to a shimeji that is on the screen: the shimeji itself says the
 * message, where it is. The bubble goes on the side with room on the screen and follows
 * the shimeji if it moves. It never takes the keyboard focus. Use it on the Swing thread.
 */
final class SpeechBubble extends JWindow
{
    private static final long serialVersionUID = 1L;
    private static final Logger log = Logger.getLogger( SpeechBubble.class.getName( ) );

    /** How far the bubble reaches over the shimeji's window (its picture has empty margins). */
    private static final double OVERLAP = 0.2;

    private final transient Supplier<Rectangle> speaker;
    private final transient BufferedImage tailRightImage;
    private final transient BufferedImage tailLeftImage;
    private final transient Runnable onClick;
    private final transient Runnable onClosed;
    private final Timer lifeTimer;
    private final Timer followTimer;
    private transient BufferedImage current;
    private boolean closed;

    /**
     * @param speaker where the shimeji is on the screen, asked again while the bubble is shown
     *                (null = it is gone)
     */
    SpeechBubble( final Notification notification, final int waiting, final Supplier<Rectangle> speaker, final Runnable onClosed )
    {
        this.speaker = speaker;
        this.onClick = notification.onClick( );
        this.onClosed = onClosed;

        final double scale = Math.max( 1.0, Toolkit.getDefaultToolkit( ).getScreenResolution( ) / 96.0 );
        tailRightImage = BubblePainter.renderBubble( notification, waiting, scale, true );
        tailLeftImage = BubblePainter.renderBubble( notification, waiting, scale, false );
        current = tailRightImage;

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
                g.drawImage( current, 0, 0, null );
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
                if( !closed )
                {
                    lifeTimer.restart( );
                }
            }
        } );
        setContentPane( panel );

        lifeTimer = new Timer( notification.seconds( ) * 1000, e -> close( ) );
        lifeTimer.setRepeats( false );
        followTimer = new Timer( 50, e -> follow( ) );
    }

    void showBubble( )
    {
        follow( );
        if( closed )
        {
            return;
        }
        setVisible( true );
        toFront( );
        lifeTimer.start( );
        followTimer.start( );
    }

    void close( )
    {
        if( closed )
        {
            return;
        }
        closed = true;
        lifeTimer.stop( );
        followTimer.stop( );
        dispose( );
        onClosed.run( );
    }

    /** Puts the bubble next to the shimeji, on the side with room. */
    private void follow( )
    {
        final Rectangle mascot = speaker.get( );
        if( mascot == null )
        {
            close( ); // the shimeji went away
            return;
        }
        final Rectangle screen = screenOf( new Point( mascot.x + mascot.width / 2, mascot.y + mascot.height / 2 ) );
        final int width = tailRightImage.getWidth( );
        final int height = tailRightImage.getHeight( );
        final int overlap = (int)( mascot.width * OVERLAP );

        // Left of the shimeji (tail pointing right at it) if it fits, otherwise right of it
        final boolean onLeft = mascot.x + overlap - width >= screen.x;
        final BufferedImage image = onLeft ? tailRightImage : tailLeftImage;
        final int x = onLeft ? mascot.x + overlap - width : mascot.x + mascot.width - overlap;
        // Tail at about the height of the head
        final int headY = mascot.y + (int)( mascot.height * 0.35 );
        final int y = Math.max( screen.y, Math.min( screen.y + screen.height - height, headY - height / 2 ) );

        if( image != current )
        {
            current = image;
            repaint( );
        }
        if( getX( ) != x || getY( ) != y || getWidth( ) != width || getHeight( ) != height )
        {
            setBounds( x, y, width, height );
        }
    }

    private static Rectangle screenOf( final Point point )
    {
        for( final GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment( ).getScreenDevices( ) )
        {
            final GraphicsConfiguration config = device.getDefaultConfiguration( );
            if( config.getBounds( ).contains( point ) )
            {
                return usable( config );
            }
        }
        return usable( GraphicsEnvironment.getLocalGraphicsEnvironment( ).getDefaultScreenDevice( ).getDefaultConfiguration( ) );
    }

    private static Rectangle usable( final GraphicsConfiguration config )
    {
        final Rectangle bounds = config.getBounds( );
        final Insets insets = Toolkit.getDefaultToolkit( ).getScreenInsets( config );
        return new Rectangle( bounds.x + insets.left, bounds.y + insets.top,
                              bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom );
    }
}
