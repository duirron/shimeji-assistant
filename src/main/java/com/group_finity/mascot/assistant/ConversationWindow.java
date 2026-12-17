package com.group_finity.mascot.assistant;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * A simple chat between this computer and another one, like the old MSN: messages and a
 * "Vibrar" button that shakes the other side. While a conversation is open the shimeji sits
 * there, sulking. Swing thread only.
 */
final class ConversationWindow extends JFrame
{
    private static final long serialVersionUID = 1L;
    private static final Map<String, ConversationWindow> OPEN = new HashMap<>( );
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern( "HH:mm" );

    /** Sends to the other computer: (action, text) -> its answer. Runs off the Swing thread. */
    private final transient BiFunction<String, String, String> sender;
    private final String computer;
    private final JTextArea history = new JTextArea( );
    private final JTextField input = new JTextField( );

    /** Opens (or brings to the front) the conversation with a computer. */
    static ConversationWindow open( final String computer, final BiFunction<String, String, String> sender, final boolean focus )
    {
        ConversationWindow window = OPEN.get( computer );
        if( window == null || !window.isDisplayable( ) )
        {
            window = new ConversationWindow( computer, sender );
            OPEN.put( computer, window );
            Companion.sulk( true );
        }
        if( !window.isVisible( ) )
        {
            window.setFocusableWindowState( focus );
            window.setVisible( true );
            window.setFocusableWindowState( true );
        }
        if( focus )
        {
            window.toFront( );
            window.input.requestFocusInWindow( );
        }
        return window;
    }

    static boolean anyOpen( )
    {
        return OPEN.values( ).stream( ).anyMatch( ConversationWindow::isDisplayable );
    }

    /** A message that came from the other computer. */
    static void received( final String computer, final String text, final BiFunction<String, String, String> sender )
    {
        final ConversationWindow window = open( computer, sender, false );
        window.add( computer, text );
        Toolkit.getDefaultToolkit( ).beep( );
    }

    /** The other computer asked for attention: the window shakes, like the old MSN. */
    static void shakeOpen( final String computer )
    {
        final ConversationWindow window = OPEN.get( computer );
        if( window != null && window.isDisplayable( ) )
        {
            window.add( "", computer + " chamou sua atenção!" );
            window.shake( );
        }
    }

    private ConversationWindow( final String computer, final BiFunction<String, String, String> sender )
    {
        super( "Conversa com " + computer );
        this.computer = computer;
        this.sender = sender;
        setDefaultCloseOperation( DISPOSE_ON_CLOSE );
        setAlwaysOnTop( true );

        history.setEditable( false );
        history.setLineWrap( true );
        history.setWrapStyleWord( true );
        history.setFont( new Font( "Segoe UI", Font.PLAIN, 14 ) );
        history.setBorder( BorderFactory.createEmptyBorder( 8, 10, 8, 10 ) );
        input.setFont( new Font( "Segoe UI", Font.PLAIN, 14 ) );
        input.addActionListener( e -> sendText( ) );

        final JButton send = new JButton( "Enviar" );
        send.addActionListener( e -> sendText( ) );
        final JButton nudge = new JButton( "Vibrar" );
        nudge.setToolTipText( "Faz o Aizen de " + computer + " tremer, como o antigo MSN" );
        nudge.addActionListener( e ->
        {
            add( "", "Você chamou a atenção de " + computer + "." );
            shake( );
            deliver( "vibrar", null );
        } );

        final JButton file = new JButton( "Arquivo" );
        file.setToolTipText( "Manda um arquivo. Também dá para arrastar para a conversa" );
        file.addActionListener( e -> Assistant.chooseFiles( computer ) );
        FileTransfer.acceptDrops( history, files -> Assistant.sendFiles( computer, files, text -> add( "", text ) ) );

        final JPanel buttons = new JPanel( new BorderLayout( 4, 0 ) );
        buttons.add( file, BorderLayout.CENTER );
        buttons.add( nudge, BorderLayout.WEST );
        buttons.add( send, BorderLayout.EAST );
        final JPanel bottom = new JPanel( new BorderLayout( 6, 0 ) );
        bottom.setBorder( BorderFactory.createEmptyBorder( 6, 6, 6, 6 ) );
        bottom.add( input, BorderLayout.CENTER );
        bottom.add( buttons, BorderLayout.EAST );

        final JScrollPane scroll = new JScrollPane( history );
        scroll.setPreferredSize( new Dimension( 380, 300 ) );
        getContentPane( ).add( scroll, BorderLayout.CENTER );
        getContentPane( ).add( bottom, BorderLayout.SOUTH );
        pack( );
        final java.awt.Rectangle screen = getGraphicsConfiguration( ).getBounds( );
        setLocation( screen.x + screen.width - getWidth( ) - 40, screen.y + screen.height - getHeight( ) - 80 );

        addWindowListener( new WindowAdapter( )
        {
            @Override
            public void windowClosed( final WindowEvent e )
            {
                OPEN.remove( computer, ConversationWindow.this ); // a newer window of the same computer stays
                if( !anyOpen( ) )
                {
                    Companion.sulk( false );
                }
            }
        } );
    }

    private void sendText( )
    {
        final String text = input.getText( ).strip( );
        if( text.isEmpty( ) )
        {
            return;
        }
        input.setText( "" );
        add( "Você", text );
        deliver( "conversa", text );
    }

    private void deliver( final String action, final String text )
    {
        CompletableFuture.supplyAsync( ( ) -> sender.apply( action, text ) ).thenAccept( reply -> SwingUtilities.invokeLater( ( ) ->
        {
            if( reply != null && !reply.equals( "ok" ) )
            {
                add( "", reply );
            }
        } ) );
    }

    private void add( final String who, final String text )
    {
        final String time = LocalTime.now( ).format( HOUR );
        history.append( ( who.isEmpty( ) ? "— " + text + " —" : "[" + time + "] " + who + ": " + text ) + "\n" );
        history.setCaretPosition( history.getDocument( ).getLength( ) );
    }

    private void shake( )
    {
        final Point start = getLocation( );
        final int[ ] step = { 0 };
        final Timer timer = new Timer( 30, null );
        timer.addActionListener( e ->
        {
            step[ 0 ]++;
            if( step[ 0 ] > 16 )
            {
                timer.stop( );
                setLocation( start );
                return;
            }
            final int dx = step[ 0 ] % 2 == 0 ? 9 : -9;
            final int dy = step[ 0 ] % 4 < 2 ? 4 : -4;
            setLocation( start.x + dx, start.y + dy );
        } );
        timer.start( );
        Toolkit.getDefaultToolkit( ).beep( );
    }
}
