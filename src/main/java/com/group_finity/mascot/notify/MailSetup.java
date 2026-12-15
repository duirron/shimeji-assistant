package com.group_finity.mascot.notify;

import java.awt.GridLayout;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.Store;

/** Assistente > "Configurar e-mail...": asks for the account, tries it and only then keeps it. */
final class MailSetup
{
    private static final Logger log = Logger.getLogger( MailSetup.class.getName( ) );
    private static final String TITLE = "E-mail do Aizen";

    private static final Map<String, String> SERVERS = Map.of( "gmail.com", "imap.gmail.com", "googlemail.com", "imap.gmail.com",
            "yahoo.com", "imap.mail.yahoo.com", "yahoo.com.br", "imap.mail.yahoo.com", "icloud.com", "imap.mail.me.com",
            "uol.com.br", "imap.uol.com.br", "terra.com.br", "imap.terra.com.br", "zoho.com", "imap.zoho.com" );

    private MailSetup( )
    {
    }

    /** Swing thread. @param changed called after a working account was kept, or the account was removed */
    static void ask( final NotifyConfig config, final Runnable changed )
    {
        final JTextField user = new JTextField( config.get( "email.usuario", "" ), 30 );
        final JPasswordField password = new JPasswordField( );
        final JTextField host = new JTextField( config.get( "email.servidor", "" ) );
        final JPanel fields = new JPanel( new GridLayout( 0, 1, 0, 3 ) );
        fields.add( new JLabel( "Seu e-mail" ) );
        fields.add( user );
        fields.add( new JLabel( "Senha de app (não é a sua senha normal)" ) );
        fields.add( password );
        fields.add( new JLabel( "Servidor IMAP (em branco: eu descubro)" ) );
        fields.add( host );
        fields.add( new JLabel( "No Gmail, crie a senha de app em myaccount.google.com/apppasswords" ) );
        final Object[ ] options = { "Salvar", "Parar de ver e-mails", "Cancelar" };
        final int choice = JOptionPane.showOptionDialog( null, fields, TITLE, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[ 0 ] );
        if( choice == 1 )
        {
            try
            {
                config.set( "email.senha.windows", "" );
                changed.run( );
            }
            catch( final IOException e )
            {
                log.log( Level.WARNING, "Could not save the e-mail settings", e );
            }
        }
        if( choice != 0 )
        {
            return;
        }

        final String address = user.getText( ).strip( );
        final String domain = address.substring( address.indexOf( '@' ) + 1 ).toLowerCase( Locale.ROOT );
        final String server = host.getText( ).isBlank( ) ? SERVERS.getOrDefault( domain, "imap." + domain ) : host.getText( ).strip( );
        final String typed = new String( password.getPassword( ) );
        // Google shows its app passwords in groups separated by spaces
        final String secret = server.equals( "imap.gmail.com" ) ? typed.replace( " ", "" ) : typed;
        final MailWatcher.Account account = new MailWatcher.Account( server, config.getInt( "email.porta", 993 ), address, secret );
        new SwingWorker<String, Void>( )
        {
            @Override
            protected String doInBackground( )
            {
                try( Store store = account.connect( ) )
                {
                    account.save( config );
                    return "";
                }
                catch( final AuthenticationFailedException e )
                {
                    return "O servidor recusou o usuário ou a senha. Use uma senha de app e confira se o IMAP está ligado na conta.\n"
                           + "Contas Microsoft (Outlook, Hotmail, 365) não aceitam esse tipo de senha: para elas, deixe o Outlook clássico aberto.";
                }
                catch( final Exception e )
                {
                    log.log( Level.INFO, "E-mail not set up: {0}", e.toString( ) );
                    return "Não consegui falar com " + server + ". Confira o servidor IMAP.";
                }
            }

            @Override
            protected void done( )
            {
                String problem;
                try
                {
                    problem = get( );
                }
                catch( final Exception e )
                {
                    problem = "Não consegui salvar.";
                }
                if( problem.isEmpty( ) )
                {
                    changed.run( );
                    JOptionPane.showMessageDialog( null, "Pronto! Eu aviso quando chegar e-mail.", TITLE, JOptionPane.INFORMATION_MESSAGE );
                    return;
                }
                JOptionPane.showMessageDialog( null, problem, TITLE, JOptionPane.WARNING_MESSAGE );
                ask( config, changed );
            }
        }.execute( );
    }
}
