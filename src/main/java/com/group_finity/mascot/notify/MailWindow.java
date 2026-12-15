package com.group_finity.mascot.notify;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Insets;
import java.awt.event.KeyEvent;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/**
 * "Ver mais": the whole text of an e-mail. Only text: pictures, links and attachments are
 * never loaded, so the sender does not know it was read.
 */
final class MailWindow extends JFrame
{
    private static final long serialVersionUID = 1L;

    /**
     * @param open opens the e-mail in Outlook, or null when it did not come from there
     * @param answer starts an answer, or null when there is no way to send one
     */
    static void show( final String from, final String subject, final String when, final String text, final Runnable open, final Runnable answer )
    {
        SwingUtilities.invokeLater( ( ) -> new MailWindow( from, subject, when, text, open, answer ).setVisible( true ) );
    }

    private MailWindow( final String from, final String subject, final String when, final String text, final Runnable open, final Runnable answer )
    {
        super( subject.isEmpty( ) ? "(sem assunto)" : subject );
        setDefaultCloseOperation( DISPOSE_ON_CLOSE );

        // Text areas, not labels: a label would show HTML written by the sender
        final JPanel top = new JPanel( new BorderLayout( 0, 4 ) );
        top.setBorder( BorderFactory.createEmptyBorder( 14, 16, 10, 16 ) );
        top.add( plain( getTitle( ), new Font( "Segoe UI", Font.BOLD, 18 ), false ), BorderLayout.NORTH );
        top.add( plain( when.isEmpty( ) ? from : from + "\n" + when, new Font( "Segoe UI", Font.PLAIN, 13 ), false ), BorderLayout.CENTER );

        final JTextArea body = plain( text.isBlank( ) ? "(sem texto)" : text, new Font( "Segoe UI", Font.PLAIN, 15 ), true );
        body.setMargin( new Insets( 12, 16, 12, 16 ) );
        final JScrollPane scroll = new JScrollPane( body );
        scroll.setPreferredSize( new Dimension( 720, 480 ) );

        final JPanel bottom = new JPanel( new FlowLayout( FlowLayout.RIGHT ) );
        if( answer != null )
        {
            final JButton reply = new JButton( "Responder" );
            reply.addActionListener( e ->
            {
                dispose( );
                answer.run( );
            } );
            bottom.add( reply );
        }
        if( open != null )
        {
            final JButton more = new JButton( "Abrir no Outlook" );
            more.addActionListener( e -> open.run( ) );
            bottom.add( more );
        }
        final JButton close = new JButton( "Fechar" );
        close.addActionListener( e -> dispose( ) );
        bottom.add( close );
        getRootPane( ).registerKeyboardAction( e -> dispose( ), KeyStroke.getKeyStroke( KeyEvent.VK_ESCAPE, 0 ), JComponent.WHEN_IN_FOCUSED_WINDOW );

        add( top, BorderLayout.NORTH );
        add( scroll, BorderLayout.CENTER );
        add( bottom, BorderLayout.SOUTH );
        pack( );
        setLocationRelativeTo( null );
        setAlwaysOnTop( true ); // comes to the front once; then it is like any other window
        SwingUtilities.invokeLater( ( ) -> setAlwaysOnTop( false ) );
    }

    private static JTextArea plain( final String text, final Font font, final boolean background )
    {
        final JTextArea area = new JTextArea( text );
        area.setEditable( false );
        area.setLineWrap( true );
        area.setWrapStyleWord( true );
        area.setOpaque( background );
        area.setFont( font );
        area.setCaretPosition( 0 );
        return area;
    }
}
