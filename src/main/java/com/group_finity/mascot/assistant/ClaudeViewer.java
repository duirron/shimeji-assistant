package com.group_finity.mascot.assistant;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * "Claude de casa": a window showing the VS Code window of another computer, refreshed
 * every second or so. Clicks on it, the text typed below and the keys of the buttons go
 * to that VS Code, so Claude can be read and answered from here.
 */
final class ClaudeViewer extends JFrame
{
    private static final long serialVersionUID = 1L;
    private static final Logger log = Logger.getLogger( ClaudeViewer.class.getName( ) );
    private static final Map<String, ClaudeViewer> OPEN = new HashMap<>( );

    private final transient ServerLink link;
    private final String computer;
    private final transient ExecutorService worker = Executors.newSingleThreadExecutor( r ->
    {
        final Thread thread = new Thread( r, "Shimeji Claude viewer" );
        thread.setDaemon( true );
        return thread;
    } );
    private final JLabel status = new JLabel( "Conectando..." );
    private final JTextField input = new JTextField( );
    private final Screen screen = new Screen( );
    private volatile boolean open = true;
    /** Turns of the wheel not sent yet: they go together, a little after the wheel stops. */
    private int wheel;
    private final javax.swing.Timer wheelTimer = new javax.swing.Timer( 150, e -> sendWheel( ) );
    /** Actions waiting their turn: the picture is taken only after the last one. */
    private final java.util.concurrent.atomic.AtomicInteger queued = new java.util.concurrent.atomic.AtomicInteger( );
    private volatile BufferedImage image;

    /** Opens (or brings to the front) the viewer of a computer's Claude. Swing thread. */
    static void show( final ServerLink link, final String computer )
    {
        final ClaudeViewer existing = OPEN.get( computer );
        if( existing != null && existing.isDisplayable( ) )
        {
            existing.toFront( );
            return;
        }
        final ClaudeViewer viewer = new ClaudeViewer( link, computer );
        OPEN.put( computer, viewer );
        viewer.setVisible( true );
        viewer.refreshLoop( );
    }

    private ClaudeViewer( final ServerLink link, final String computer )
    {
        super( "Claude de " + computer + " (VS Code)" );
        this.link = link;
        this.computer = computer;
        setDefaultCloseOperation( DISPOSE_ON_CLOSE );
        addWindowListener( new WindowAdapter( )
        {
            @Override
            public void windowClosed( final WindowEvent e )
            {
                open = false;
                wheelTimer.stop( );
                OPEN.remove( computer, ClaudeViewer.this ); // a newer window of the same computer stays
                worker.shutdownNow( );
            }
        } );

        screen.setPreferredSize( new Dimension( 1100, 650 ) );
        screen.setBackground( new Color( 0x1e, 0x1e, 0x1e ) );
        screen.addMouseListener( new MouseAdapter( )
        {
            @Override
            public void mousePressed( final MouseEvent e )
            {
                final double[ ] at = screen.fraction( e.getX( ), e.getY( ) );
                if( at != null )
                {
                    final String button = SwingUtilities.isRightMouseButton( e ) ? ",direito" : "";
                    send( "claude_clique", String.format( java.util.Locale.ROOT, "%.4f,%.4f%s", at[ 0 ], at[ 1 ], button ) );
                }
            }
        } );
        wheelTimer.setRepeats( false );
        screen.addMouseWheelListener( ( MouseWheelEvent e ) ->
        {
            wheel -= e.getWheelRotation( );
            wheelTimer.restart( );
        } );

        input.setFont( new Font( "Segoe UI", Font.PLAIN, 14 ) );
        input.addActionListener( e -> sendText( ) );
        final JButton sendButton = new JButton( "Enviar" );
        sendButton.addActionListener( e -> sendText( ) );
        final JPanel typing = new JPanel( new BorderLayout( 6, 0 ) );
        typing.add( new JLabel( "Digitar no VS Code: " ), BorderLayout.WEST );
        typing.add( input, BorderLayout.CENTER );
        typing.add( sendButton, BorderLayout.EAST );

        final JPanel keys = new JPanel( new FlowLayout( FlowLayout.LEFT, 4, 0 ) );
        for( final String[ ] key : new String[ ][ ] { { "Enter", "enter" }, { "Esc", "esc" }, { "Tab", "tab" }, { "↑", "cima" },
                                                    { "↓", "baixo" }, { "⌫", "apagar" }, { "Ctrl+C", "ctrl+c" } } )
        {
            final JButton button = new JButton( key[ 0 ] );
            button.setFocusable( false );
            button.addActionListener( e -> send( "claude_tecla", key[ 1 ] ) );
            keys.add( button );
        }
        keys.add( status );

        final JPanel bottom = new JPanel( new BorderLayout( 0, 6 ) );
        bottom.setBorder( BorderFactory.createEmptyBorder( 8, 8, 8, 8 ) );
        bottom.add( typing, BorderLayout.NORTH );
        bottom.add( keys, BorderLayout.SOUTH );

        getContentPane( ).add( screen, BorderLayout.CENTER );
        getContentPane( ).add( bottom, BorderLayout.SOUTH );
        pack( );
        setLocationRelativeTo( null );
    }

    private void sendText( )
    {
        final String text = input.getText( );
        if( text.isBlank( ) )
        {
            return;
        }
        input.setText( "" );
        send( "claude_texto", text );
        send( "claude_tecla", "enter" );
    }

    /** All the turns of the wheel in one action (at most a long page each way). Swing thread. */
    private void sendWheel( )
    {
        final int lines = Math.max( -30, Math.min( 30, wheel * 3 ) );
        wheel = 0;
        if( lines != 0 )
        {
            send( "claude_clique", "rolar," + lines );
        }
    }

    /** Sends an action to the other computer, then refreshes the picture after the last one waiting. */
    private void send( final String action, final String text )
    {
        queued.incrementAndGet( );
        worker.execute( ( ) ->
        {
            final String reply = link.send( computer, action, text );
            if( queued.decrementAndGet( ) == 0 )
            {
                refreshOnce( );
            }
            if( !"ok".equals( reply ) )
            {
                setStatus( reply ); // after the picture, whose own status would hide it
            }
        } );
    }

    private void refreshLoop( )
    {
        worker.execute( ( ) ->
        {
            if( !open )
            {
                return;
            }
            refreshOnce( );
            try
            {
                Thread.sleep( 900 );
            }
            catch( final InterruptedException e )
            {
                Thread.currentThread( ).interrupt( );
                return;
            }
            refreshLoop( );
        } );
    }

    private void refreshOnce( )
    {
        final long start = System.currentTimeMillis( );
        final String reply = link.send( computer, "claude_tela", null );
        if( reply != null && reply.startsWith( "img:" ) )
        {
            try
            {
                image = ImageIO.read( new ByteArrayInputStream( Base64.getDecoder( ).decode( reply.substring( 4 ) ) ) );
                setStatus( "Atualizado (" + ( System.currentTimeMillis( ) - start ) + " ms)" );
                SwingUtilities.invokeLater( screen::repaint );
            }
            catch( final Exception e )
            {
                log.log( Level.FINE, "Bad picture", e );
            }
        }
        else
        {
            setStatus( reply );
        }
    }

    private void setStatus( final String text )
    {
        SwingUtilities.invokeLater( ( ) -> status.setText( text == null ? "" : text ) );
    }

    /** The picture, as big as fits, keeping its proportions. */
    private final class Screen extends JComponent
    {
        private static final long serialVersionUID = 1L;
        private int x, y, w, h;

        @Override
        protected void paintComponent( final Graphics graphics )
        {
            final Graphics2D g = (Graphics2D)graphics;
            g.setColor( getBackground( ) );
            g.fillRect( 0, 0, getWidth( ), getHeight( ) );
            final BufferedImage current = image;
            if( current == null )
            {
                return;
            }
            final double scale = Math.min( (double)getWidth( ) / current.getWidth( ), (double)getHeight( ) / current.getHeight( ) );
            w = (int)( current.getWidth( ) * scale );
            h = (int)( current.getHeight( ) * scale );
            x = ( getWidth( ) - w ) / 2;
            y = ( getHeight( ) - h ) / 2;
            g.setRenderingHint( RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR );
            g.drawImage( current, x, y, w, h, null );
        }

        /** Where a click falls, as fractions of the remote window; null outside the picture. */
        double[ ] fraction( final int px, final int py )
        {
            if( image == null || w == 0 || h == 0 || px < x || py < y || px >= x + w || py >= y + h )
            {
                return null;
            }
            return new double[ ] { (double)( px - x ) / w, (double)( py - y ) / h };
        }
    }
}
