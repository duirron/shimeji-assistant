package com.group_finity.mascot.notify;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * A speech bubble the user can answer in: the shimeji says something, or asks a
 * question with a text (or secret) field. Unlike the notification bubbles it takes the
 * keyboard focus. Use it on the Swing thread.
 *
 * Normally it is the bubble of a shimeji that is on the screen, next to it, where it is
 * ({@link #ChatWindow(Supplier)}). With no shimeji on the screen, a mascot picture is
 * drawn peeking in from the right edge of the screen ({@link #ChatWindow(BufferedImage)}).
 */
public final class ChatWindow extends JDialog
{
    private static final long serialVersionUID = 1L;

    private static final double VISIBLE_PART = 0.6;
    private static final double MASCOT_ZOOM = 1.5;
    /** How far the bubble reaches over the shimeji's window (its picture has empty margins). */
    private static final double OVERLAP = 0.2;

    private final double scale;
    private final int tail;
    private final transient Supplier<Rectangle> speaker;
    private final JLabel text = new JLabel( );
    private final JLabel hint = new JLabel( );
    private final JTextField plainField = new JTextField( 18 );
    private final JPasswordField secretField = new JPasswordField( 18 );
    private final JPanel inputRow = new JPanel( new BorderLayout( ) );
    private final JPanel bubble;
    private final JComponent character;
    private final Timer followTimer;

    private transient Consumer<String> onAnswer;
    private transient Runnable onCancel;
    private JTextField activeField;
    private Rectangle screen;
    /** true = the tail points right (the shimeji is on the right of the bubble). */
    private boolean tailRight = true;

    /** The bubble of a shimeji on the screen; speaker = where it is (null = it is gone). */
    public ChatWindow( final Supplier<Rectangle> speaker )
    {
        this( speaker, null );
    }

    /** No shimeji on the screen: this mascot picture peeks in from the right edge. */
    public ChatWindow( final BufferedImage mascotImage )
    {
        this( null, mascotImage );
    }

    private ChatWindow( final Supplier<Rectangle> speaker, final BufferedImage mascotImage )
    {
        super( (Frame)null );
        this.speaker = speaker;
        setUndecorated( true );
        setBackground( new Color( 0, 0, 0, 0 ) );
        setAlwaysOnTop( true );
        setType( Type.UTILITY );
        setDefaultCloseOperation( DO_NOTHING_ON_CLOSE );

        scale = Math.max( 1.0, Toolkit.getDefaultToolkit( ).getScreenResolution( ) / 96.0 );
        tail = (int)Math.round( 14 * scale );
        final int fontSize = (int)Math.round( 13 * scale );

        text.setFont( new Font( "Segoe UI", Font.PLAIN, fontSize ) );
        text.setForeground( new Color( 0x22, 0x22, 0x22 ) );
        hint.setFont( new Font( "Segoe UI", Font.PLAIN, Math.max( 9, fontSize - 3 ) ) );
        hint.setForeground( new Color( 0x77, 0x77, 0x77 ) );
        for( final JTextField field : new JTextField[ ] { plainField, secretField } )
        {
            field.setFont( new Font( "Segoe UI", Font.PLAIN, fontSize ) );
            field.addActionListener( e -> submit( ) );
        }
        inputRow.setOpaque( false );
        inputRow.setBorder( BorderFactory.createEmptyBorder( (int)( 8 * scale ), 0, (int)( 4 * scale ), 0 ) );

        bubble = new JPanel( new BorderLayout( ) )
        {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent( final Graphics graphics )
            {
                paintBubble( (Graphics2D)graphics, getWidth( ), getHeight( ) );
            }
        };
        bubble.setOpaque( false );
        bubble.add( text, BorderLayout.NORTH );
        bubble.add( inputRow, BorderLayout.CENTER );
        bubble.add( hint, BorderLayout.SOUTH );

        final JPanel content = new JPanel( new BorderLayout( ) );
        content.setOpaque( false );
        content.add( bubble, BorderLayout.CENTER );

        if( mascotImage != null )
        {
            final BufferedImage mascot = PeekWindow.scaleImage( PeekWindow.trimTransparentBorder( mascotImage ), scale * MASCOT_ZOOM );
            character = new JComponent( )
            {
                private static final long serialVersionUID = 1L;

                @Override
                protected void paintComponent( final Graphics graphics )
                {
                    // Drawn wider than this panel: the rest of the body is behind the screen edge
                    graphics.drawImage( mascot, 0, ( getHeight( ) - mascot.getHeight( ) ) / 2, null );
                }
            };
            character.setPreferredSize( new Dimension( (int)Math.round( mascot.getWidth( ) * VISIBLE_PART ), mascot.getHeight( ) ) );
            content.add( character, BorderLayout.EAST );
        }
        else
        {
            character = null;
        }
        setPadding( );
        setContentPane( content );

        content.getInputMap( JComponent.WHEN_IN_FOCUSED_WINDOW ).put( KeyStroke.getKeyStroke( KeyEvent.VK_ESCAPE, 0 ), "cancel" );
        content.getActionMap( ).put( "cancel", new javax.swing.AbstractAction( )
        {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed( final java.awt.event.ActionEvent e )
            {
                if( onCancel != null )
                {
                    onCancel.run( );
                }
            }
        } );

        followTimer = new Timer( 50, e -> relayout( ) );
    }

    /** What Esc does; null = Esc does nothing (the password question cannot be skipped). */
    public void setOnCancel( final Runnable onCancel )
    {
        this.onCancel = onCancel;
    }

    /** Shows the bubble next to the shimeji (or at the right edge of the screen with the mouse). */
    public void open( )
    {
        if( speaker == null )
        {
            screen = usable( screenWithMouse( ) );
        }
        relayout( );
        setVisible( true );
        ForegroundApp.forceForeground( this );
        focusField( );
        if( speaker != null )
        {
            followTimer.start( );
        }
    }

    /** Shows the bubble without taking the keyboard from what the user is typing (for buttons only). */
    public void openWithoutFocus( )
    {
        setFocusableWindowState( false );
        relayout( );
        setVisible( true );
        if( speaker != null )
        {
            followTimer.start( );
        }
    }

    @Override
    public void dispose( )
    {
        followTimer.stop( );
        super.dispose( );
    }

    /** The shimeji just talks. */
    public void say( final String message )
    {
        onAnswer = null;
        activeField = null;
        inputRow.removeAll( );
        setText( message, "" );
    }

    /** The shimeji asks something; the answer comes back when the user presses Enter. */
    public void ask( final String question, final boolean secret, final String initial, final Consumer<String> answer )
    {
        onAnswer = answer;
        activeField = secret ? secretField : plainField;
        activeField.setText( initial == null ? "" : initial );
        activeField.selectAll( );
        inputRow.removeAll( );
        inputRow.add( activeField, BorderLayout.CENTER );
        setText( question, onCancel != null ? "Enter para responder • Esc para sair" : "Enter para responder" );
        if( isVisible( ) && !( isFocused( ) && ForegroundApp.isForeground( this ) ) )
        {
            // e.g. after the shimeji let the cursor go: take the keyboard again for the answer
            ForegroundApp.forceForeground( this );
        }
        focusField( );
    }

    /**
     * The shimeji asks a question with buttons (for example Sim / Não); the number of the
     * button clicked comes back.
     */
    public void choose( final String question, final java.util.List<String> options, final java.util.function.IntConsumer answer )
    {
        onAnswer = null;
        activeField = null;
        inputRow.removeAll( );
        final JPanel buttons = new JPanel( new java.awt.FlowLayout( java.awt.FlowLayout.RIGHT, (int)( 6 * scale ), 0 ) );
        buttons.setOpaque( false );
        final java.util.concurrent.atomic.AtomicBoolean answered = new java.util.concurrent.atomic.AtomicBoolean( );
        for( int i = 0; i < options.size( ); i++ )
        {
            final int index = i;
            final javax.swing.JButton button = new javax.swing.JButton( options.get( i ) );
            button.setFont( text.getFont( ) );
            button.setFocusable( false );
            button.addActionListener( e ->
            {
                if( answered.compareAndSet( false, true ) )
                {
                    answer.accept( index );
                }
            } );
            buttons.add( button );
        }
        inputRow.add( buttons, BorderLayout.CENTER );
        setText( question, onCancel != null ? "Esc para fechar" : "" );
    }

    /** Takes the keyboard focus back if another window has it (the password lock keeps it here). */
    public void takeFocus( )
    {
        if( isVisible( ) && !hasKeyboard( ) )
        {
            ForegroundApp.forceForeground( this );
            focusField( );
        }
    }

    /** True if what is typed goes to the answer: for Windows and for Java, which do not always agree. */
    public boolean hasKeyboard( )
    {
        return isFocused( ) && ForegroundApp.isForeground( this ) && ( activeField == null || activeField.isFocusOwner( ) );
    }

    /** Where the shimeji's hand is on the screen (it holds the mouse cursor there). */
    public Point handPoint( )
    {
        final Rectangle mascot = speaker != null ? speaker.get( ) : null;
        if( mascot != null )
        {
            // Middle of the shimeji, a little low: about where its hands are
            return new Point( mascot.x + mascot.width / 2, mascot.y + (int)( mascot.height * 0.6 ) );
        }
        if( character != null )
        {
            final Point corner = getContentPane( ).getLocationOnScreen( );
            return new Point( corner.x + character.getX( ) + (int)( 8 * scale ),
                              corner.y + character.getY( ) + character.getHeight( ) / 2 + (int)( 10 * scale ) );
        }
        final Point corner = getLocationOnScreen( );
        return new Point( corner.x + getWidth( ) - 4, corner.y + getHeight( ) / 2 );
    }

    private void setText( final String message, final String hintText )
    {
        final int maxWidth = (int)Math.round( 300 * scale );
        final String html = escape( message ).replace( "\n", "<br>" );
        text.setText( "<html>" + html + "</html>" );
        if( text.getPreferredSize( ).width > maxWidth )
        {
            text.setText( "<html><div style='width:" + maxWidth + "px'>" + html + "</div></html>" );
        }
        hint.setText( hintText );
        hint.setVisible( !hintText.isEmpty( ) );
        pack( );
        relayout( );
    }

    /** Room inside the bubble, plus room for the tail on the shimeji's side. */
    private void setPadding( )
    {
        final int pad = (int)Math.round( 14 * scale );
        bubble.setBorder( tailRight ? BorderFactory.createEmptyBorder( pad, pad, pad, pad + tail )
                                    : BorderFactory.createEmptyBorder( pad, pad + tail, pad, pad ) );
    }

    private void relayout( )
    {
        if( speaker != null )
        {
            final Rectangle mascot = speaker.get( );
            if( mascot == null )
            {
                return; // the shimeji is not shown right now: stay where we are
            }
            final Rectangle area = usable( screenOf( new Point( mascot.x + mascot.width / 2, mascot.y + mascot.height / 2 ) ) );
            final int overlap = (int)( mascot.width * OVERLAP );
            final boolean onLeft = mascot.x + overlap - getWidth( ) >= area.x;
            if( onLeft != tailRight )
            {
                tailRight = onLeft;
                setPadding( );
                pack( );
            }
            final int x = onLeft ? mascot.x + overlap - getWidth( ) : mascot.x + mascot.width - overlap;
            final int headY = mascot.y + (int)( mascot.height * 0.35 );
            final int y = Math.max( area.y, Math.min( area.y + area.height - getHeight( ), headY - getHeight( ) / 2 ) );
            if( getX( ) != x || getY( ) != y )
            {
                setLocation( x, y );
            }
        }
        else if( screen != null )
        {
            setLocation( screen.x + screen.width - getWidth( ), screen.y + ( screen.height - getHeight( ) ) / 2 );
        }
        repaint( );
    }

    private void focusField( )
    {
        if( activeField != null && isVisible( ) )
        {
            SwingUtilities.invokeLater( ( ) -> activeField.requestFocusInWindow( ) );
        }
    }

    private void submit( )
    {
        if( onAnswer == null || activeField == null )
        {
            return;
        }
        final String value = activeField == secretField ? new String( secretField.getPassword( ) ) : plainField.getText( );
        secretField.setText( "" );
        final Consumer<String> answer = onAnswer;
        onAnswer = null;
        answer.accept( value );
    }

    private void paintBubble( final Graphics2D g, final int width, final int height )
    {
        g.setRenderingHint( RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON );
        final float stroke = (float)( 1.5 * scale );
        final double boxW = width - tail - stroke;
        final double boxH = height - stroke;
        final double boxX = tailRight ? stroke / 2 : tail + stroke / 2;
        final double arc = 20 * scale;
        final Area outline = new Area( new RoundRectangle2D.Double( boxX, stroke / 2, boxW, boxH, arc, arc ) );
        final Path2D tailShape = new Path2D.Double( );
        final double tailY = height / 2.0;
        if( tailRight )
        {
            tailShape.moveTo( boxX + boxW - stroke, tailY - tail * 0.7 );
            tailShape.lineTo( width - stroke, tailY );
            tailShape.lineTo( boxX + boxW - stroke, tailY + tail * 0.7 );
        }
        else
        {
            tailShape.moveTo( boxX + stroke, tailY - tail * 0.7 );
            tailShape.lineTo( stroke, tailY );
            tailShape.lineTo( boxX + stroke, tailY + tail * 0.7 );
        }
        tailShape.closePath( );
        outline.add( new Area( tailShape ) );
        g.setColor( new Color( 255, 255, 255, 250 ) );
        g.fill( outline );
        g.setColor( new Color( 0x44, 0x44, 0x44 ) );
        g.setStroke( new BasicStroke( stroke ) );
        g.draw( outline );
    }

    private static GraphicsConfiguration screenWithMouse( )
    {
        final PointerInfo pointer = MouseInfo.getPointerInfo( );
        return pointer != null ? pointer.getDevice( ).getDefaultConfiguration( )
                               : GraphicsEnvironment.getLocalGraphicsEnvironment( ).getDefaultScreenDevice( ).getDefaultConfiguration( );
    }

    private static GraphicsConfiguration screenOf( final Point point )
    {
        for( final GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment( ).getScreenDevices( ) )
        {
            if( device.getDefaultConfiguration( ).getBounds( ).contains( point ) )
            {
                return device.getDefaultConfiguration( );
            }
        }
        return screenWithMouse( );
    }

    private static Rectangle usable( final GraphicsConfiguration config )
    {
        final Rectangle bounds = config.getBounds( );
        final Insets insets = Toolkit.getDefaultToolkit( ).getScreenInsets( config );
        return new Rectangle( bounds.x + insets.left, bounds.y + insets.top,
                              bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom );
    }

    private static String escape( final String value )
    {
        return value.replace( "&", "&amp;" ).replace( "<", "&lt;" ).replace( ">", "&gt;" );
    }
}
