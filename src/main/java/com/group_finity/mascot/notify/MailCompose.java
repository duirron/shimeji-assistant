package com.group_finity.mascot.notify;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Insets;
import java.io.UnsupportedEncodingException;
import java.util.Date;
import java.util.UUID;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/** Writes an e-mail, or an answer to one, and sends it through the SMTP server of the settings. */
final class MailCompose extends JFrame
{
    private static final long serialVersionUID = 1L;
    private static final String TITLE = "E-mail do Aizen";

    /** What an answer needs to know about the e-mail it answers. */
    record Original( String replyTo, String subject, String messageId, String text )
    {
    }

    private final transient NotifyConfig config;
    private final transient Original original;
    private final JTextField to = new JTextField( );
    private final JTextField subject = new JTextField( );
    private final JTextArea body = new JTextArea( );
    private final JButton send = new JButton( "Enviar" );

    /** Whether sending is switched on and set up. */
    static boolean isReady( final NotifyConfig config )
    {
        return config.getBoolean( "smtp.enviar", false ) && MailServer.load( config, MailServer.SMTP ) != null;
    }

    /** @param original the e-mail to answer, or null for a new one */
    static void open( final NotifyConfig config, final Original original )
    {
        open( config, original, "", "" );
    }

    /** With what was asked to the shimeji already written. It is only sent by the button. */
    static void open( final NotifyConfig config, final Original original, final String to, final String text )
    {
        SwingUtilities.invokeLater( ( ) ->
        {
            final MailCompose window = new MailCompose( config, original );
            if( !to.isEmpty( ) )
            {
                window.to.setText( to );
            }
            window.body.insert( text, 0 );
            window.setVisible( true );
            window.toFront( );
        } );
    }

    private MailCompose( final NotifyConfig config, final Original original )
    {
        super( original == null ? "Novo e-mail" : "Responder" );
        this.config = config;
        this.original = original;
        setDefaultCloseOperation( DISPOSE_ON_CLOSE );
        if( original != null )
        {
            to.setText( original.replyTo( ) );
            subject.setText( original.subject( ).regionMatches( true, 0, "Re:", 0, 3 ) ? original.subject( ) : "Re: " + original.subject( ) );
            body.setText( "\n\n> " + original.text( ).replace( "\n", "\n> " ) );
        }

        final JPanel labels = new JPanel( new GridLayout( 0, 1, 0, 6 ) );
        labels.add( new JLabel( "Para" ) );
        labels.add( new JLabel( "Assunto" ) );
        final JPanel fields = new JPanel( new GridLayout( 0, 1, 0, 6 ) );
        fields.add( to );
        fields.add( subject );
        final JPanel top = new JPanel( new BorderLayout( 10, 0 ) );
        top.setBorder( BorderFactory.createEmptyBorder( 12, 14, 10, 14 ) );
        top.add( labels, BorderLayout.WEST );
        top.add( fields, BorderLayout.CENTER );

        body.setLineWrap( true );
        body.setWrapStyleWord( true );
        body.setFont( new Font( "Segoe UI", Font.PLAIN, 15 ) );
        body.setMargin( new Insets( 10, 14, 10, 14 ) );
        body.setCaretPosition( 0 );
        final JScrollPane scroll = new JScrollPane( body );
        scroll.setPreferredSize( new Dimension( 640, 360 ) );

        final JPanel bottom = new JPanel( new FlowLayout( FlowLayout.RIGHT ) );
        bottom.add( new JLabel( "De: " + config.get( "smtp.remetente", "" ) ) );
        send.addActionListener( e -> send( ) );
        bottom.add( send );
        final JButton cancel = new JButton( "Cancelar" );
        cancel.addActionListener( e -> dispose( ) );
        bottom.add( cancel );

        add( top, BorderLayout.NORTH );
        add( scroll, BorderLayout.CENTER );
        add( bottom, BorderLayout.SOUTH );
        pack( );
        setLocationRelativeTo( null );
        SwingUtilities.invokeLater( ( original == null ? to : body )::requestFocusInWindow );
    }

    private void send( )
    {
        final MailServer server = MailServer.load( config, MailServer.SMTP );
        if( server == null )
        {
            warn( "O envio (SMTP) não está configurado." );
            return;
        }
        final InternetAddress[ ] people;
        try
        {
            people = InternetAddress.parse( to.getText( ).replace( ';', ',' ), true );
        }
        catch( final AddressException e )
        {
            warn( "Confira o endereço em \"Para\"." );
            return;
        }
        if( people.length == 0 )
        {
            warn( "Diga para quem é o e-mail." );
            return;
        }
        final String title = subject.getText( );
        final String text = body.getText( );
        send.setEnabled( false );
        send.setText( "Enviando..." );
        new SwingWorker<Void, Void>( )
        {
            @Override
            protected Void doInBackground( ) throws Exception
            {
                deliver( server, config.get( "smtp.remetente", "" ), config.get( "smtp.nome", "" ), people, title, text,
                         original == null ? "" : original.messageId( ) );
                return null;
            }

            @Override
            protected void done( )
            {
                try
                {
                    get( );
                    dispose( );
                    JOptionPane.showMessageDialog( null, "E-mail enviado.", TITLE, JOptionPane.INFORMATION_MESSAGE );
                }
                catch( final Exception e )
                {
                    send.setEnabled( true );
                    send.setText( "Enviar" );
                    warn( "O e-mail não foi enviado: " + MailSetup.explain( e.getCause( ) == null ? e : e.getCause( ), server ) );
                }
            }
        }.execute( );
    }

    /** @param answered the Message-ID of the e-mail this one answers, or empty */
    static void deliver( final MailServer server, final String from, final String name, final InternetAddress[ ] people, final String subject,
                         final String text, final String answered ) throws MessagingException, UnsupportedEncodingException
    {
        final MimeMessage message = new MimeMessage( (Session)null )
        {
            @Override
            protected void updateMessageID( ) throws MessagingException
            {
                // The usual one has the name of this computer
                setHeader( "Message-ID", "<" + UUID.randomUUID( ) + from.substring( from.lastIndexOf( '@' ) ) + ">" );
            }
        };
        message.setFrom( name.isBlank( ) ? new InternetAddress( from ) : new InternetAddress( from, name, "UTF-8" ) );
        message.setRecipients( Message.RecipientType.TO, people );
        message.setSubject( subject.replaceAll( "\\s+", " " ), "UTF-8" );
        message.setText( text, "UTF-8" );
        message.setSentDate( new Date( ) );
        if( !answered.isBlank( ) )
        {
            final String id = answered.replaceAll( "\\s+", "" ); // written by somebody else: never a line break in a header
            message.setHeader( "In-Reply-To", id );
            message.setHeader( "References", id );
        }
        message.saveChanges( );
        try( Transport transport = server.openSmtp( ) )
        {
            transport.sendMessage( message, people );
        }
    }

    private void warn( final String text )
    {
        JOptionPane.showMessageDialog( this, text, TITLE, JOptionPane.WARNING_MESSAGE );
    }
}
