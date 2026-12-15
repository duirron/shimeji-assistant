package com.group_finity.mascot.notify;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;

import com.group_finity.mascot.notify.MailServer.Security;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.Folder;
import jakarta.mail.MessagingException;
import jakarta.mail.Store;
import jakarta.mail.Transport;

/**
 * Assistente > "Configurar e-mail...": everything about the account. Receiving (IMAP), sending
 * (SMTP) or both; each server with its address, port, security, user and password.
 */
final class MailSetup extends JDialog
{
    private static final long serialVersionUID = 1L;
    private static final Logger log = Logger.getLogger( MailSetup.class.getName( ) );
    private static final String TITLE = "E-mail do Aizen";

    /** The usual servers of a provider. */
    private record Provider( String name, String imap, String smtp, Security smtpSecurity, List<String> domains )
    {
        @Override
        public String toString( )
        {
            return name;
        }
    }

    private static final Provider OTHER = new Provider( "Outro (eu preencho)", "", "", Security.SSL, List.of( ) );
    private static final Provider[ ] PROVIDERS = { OTHER,
            new Provider( "Gmail / Google Workspace", "imap.gmail.com", "smtp.gmail.com", Security.SSL, List.of( "gmail.com", "googlemail.com" ) ),
            new Provider( "Yahoo", "imap.mail.yahoo.com", "smtp.mail.yahoo.com", Security.SSL, List.of( "yahoo.com", "yahoo.com.br" ) ),
            new Provider( "iCloud", "imap.mail.me.com", "smtp.mail.me.com", Security.STARTTLS, List.of( "icloud.com", "me.com" ) ),
            new Provider( "Zoho", "imap.zoho.com", "smtp.zoho.com", Security.SSL, List.of( "zoho.com" ) ) };

    private static MailSetup open;

    private final transient NotifyConfig config;
    private final transient Runnable changed;

    private final JRadioButton both = new JRadioButton( "Receber e enviar (IMAP + SMTP)" );
    private final JRadioButton onlyImap = new JRadioButton( "Só receber (IMAP)" );
    private final JRadioButton onlySmtp = new JRadioButton( "Só enviar (SMTP)" );
    private final JComboBox<Provider> provider = new JComboBox<>( PROVIDERS );
    private final JTextField address = new JTextField( );
    private final JTextField name = new JTextField( );
    private final JTabbedPane tabs = new JTabbedPane( );
    private final transient ServerFields imap = new ServerFields( MailServer.IMAP );
    private final transient ServerFields smtp = new ServerFields( MailServer.SMTP );
    private final JComboBox<String> folder = new JComboBox<>( );
    private final JSpinner seconds = new JSpinner( new SpinnerNumberModel( 30, 20, 3600, 10 ) );
    private final JCheckBox sameLogin = new JCheckBox( "Mesmo usuário e senha do IMAP" );
    private final JLabel status = new JLabel( " " );
    private final List<JButton> buttons = new ArrayList<>( );

    /** Swing thread. @param changed called after the settings were kept */
    static void ask( final NotifyConfig config, final Runnable changed )
    {
        if( open == null || !open.isDisplayable( ) )
        {
            open = new MailSetup( config, changed );
        }
        open.setVisible( true );
        open.toFront( );
    }

    MailSetup( final NotifyConfig config, final Runnable changed )
    {
        super( (Frame)null, TITLE, false );
        this.config = config;
        this.changed = changed;
        setDefaultCloseOperation( DISPOSE_ON_CLOSE );

        final ButtonGroup mode = new ButtonGroup( );
        final JPanel modes = new JPanel( new FlowLayout( FlowLayout.LEFT, 0, 0 ) );
        for( final JRadioButton one : List.of( both, onlyImap, onlySmtp ) )
        {
            mode.add( one );
            modes.add( one );
            one.addActionListener( e -> refresh( ) );
        }

        final Form account = new Form( );
        account.row( "Usar para", modes );
        account.row( "Provedor", provider );
        account.row( "Seu e-mail", address );
        account.row( "Seu nome (ao enviar)", name );

        folder.setEditable( true );
        final Form receiving = new Form( );
        imap.addTo( receiving );
        receiving.row( "Pasta", folder );
        receiving.row( "Conferir a cada (segundos)", seconds );
        receiving.row( "", test( "Testar IMAP", true ) );

        final Form sending = new Form( );
        smtp.addTo( sending );
        sending.row( "", sameLogin );
        sending.row( "", test( "Testar SMTP", false ) );
        tabs.addTab( "Receber (IMAP)", receiving.top( ) );
        tabs.addTab( "Enviar (SMTP)", sending.top( ) );

        final JPanel center = new JPanel( new BorderLayout( 0, 10 ) );
        center.add( tabs, BorderLayout.CENTER );
        center.add( new JLabel( "<html>Gmail: use uma <b>senha de app</b>, não a sua senha normal. Crie em myaccount.google.com/apppasswords<br>"
                                + "(a conta precisa da verificação em duas etapas). A senha fica protegida pelo Windows, só neste PC.</html>" ), BorderLayout.SOUTH );

        final JPanel actions = new JPanel( new FlowLayout( FlowLayout.RIGHT ) );
        actions.add( button( "Parar de usar e-mail", this::forget ) );
        final JButton save = button( "Salvar", this::save );
        actions.add( save );
        getRootPane( ).setDefaultButton( save );
        final JButton cancel = new JButton( "Cancelar" );
        cancel.addActionListener( e -> dispose( ) );
        actions.add( cancel );
        final JPanel bottom = new JPanel( new BorderLayout( ) );
        bottom.add( status, BorderLayout.CENTER );
        bottom.add( actions, BorderLayout.SOUTH );

        final JPanel all = new JPanel( new BorderLayout( 0, 10 ) );
        all.setBorder( BorderFactory.createEmptyBorder( 12, 14, 8, 14 ) );
        all.add( account, BorderLayout.NORTH );
        all.add( center, BorderLayout.CENTER );
        all.add( bottom, BorderLayout.SOUTH );
        add( all );

        load( );
        // After loading, so that they do not change what was saved
        provider.addActionListener( e -> useProvider( ) );
        sameLogin.addActionListener( e -> refresh( ) );
        address.addFocusListener( new FocusAdapter( )
        {
            @Override
            public void focusLost( final FocusEvent e )
            {
                addressTyped( );
            }
        } );
        pack( );
        setLocationRelativeTo( null );
    }

    private void load( )
    {
        final String imapUser = config.get( "email.usuario", "" );
        final String smtpUser = config.get( "smtp.usuario", "" );
        final boolean receives = config.getBoolean( "email.receber", true );
        final boolean sends = config.getBoolean( "smtp.enviar", false );
        final boolean fresh = imapUser.isEmpty( ) && smtpUser.isEmpty( );
        ( fresh || receives && sends ? both : sends ? onlySmtp : onlyImap ).setSelected( true );
        final String sender = config.get( "smtp.remetente", "" );
        address.setText( sender.isEmpty( ) ? imapUser : sender );
        name.setText( config.get( "smtp.nome", "" ) );
        imap.load( );
        smtp.load( );
        folder.setModel( new DefaultComboBoxModel<>( new String[ ] { config.get( "email.pasta", "INBOX" ) } ) );
        seconds.setValue( Math.clamp( config.getInt( "email.segundos", 30 ), 20, 3600 ) );
        sameLogin.setSelected( smtpUser.isEmpty( ) || config.getBoolean( "smtp.mesmaSenha", false ) );
        for( final Provider one : PROVIDERS )
        {
            if( one != OTHER && ( one.imap.equals( imap.host.getText( ) ) || one.smtp.equals( smtp.host.getText( ) ) ) )
            {
                provider.setSelectedItem( one );
                if( smtp.host.getText( ).isEmpty( ) ) // set up before there was sending
                {
                    smtp.use( one.smtp, one.smtpSecurity );
                }
            }
        }
        refresh( );
    }

    private void refresh( )
    {
        tabs.setEnabledAt( 0, !onlySmtp.isSelected( ) );
        tabs.setEnabledAt( 1, !onlyImap.isSelected( ) );
        if( !tabs.isEnabledAt( tabs.getSelectedIndex( ) ) )
        {
            tabs.setSelectedIndex( onlySmtp.isSelected( ) ? 1 : 0 );
        }
        sameLogin.setEnabled( both.isSelected( ) );
        smtp.user.setEnabled( !shared( ) );
        smtp.password.setEnabled( !shared( ) );
    }

    /** SMTP uses the user and password of the IMAP tab. */
    private boolean shared( )
    {
        return both.isSelected( ) && sameLogin.isSelected( );
    }

    private void useProvider( )
    {
        final Provider chosen = (Provider)provider.getSelectedItem( );
        if( chosen != null && chosen != OTHER )
        {
            imap.use( chosen.imap, Security.SSL );
            smtp.use( chosen.smtp, chosen.smtpSecurity );
        }
    }

    /** Fills in what can be known from the address; never over something already typed. */
    private void addressTyped( )
    {
        final String typed = address.getText( ).strip( );
        final int at = typed.indexOf( '@' );
        if( at < 1 || at == typed.length( ) - 1 )
        {
            return;
        }
        for( final ServerFields one : List.of( imap, smtp ) )
        {
            if( one.user.getText( ).isBlank( ) )
            {
                one.user.setText( typed );
            }
        }
        if( !imap.host.getText( ).isBlank( ) || !smtp.host.getText( ).isBlank( ) )
        {
            return;
        }
        final String domain = typed.substring( at + 1 ).toLowerCase( Locale.ROOT );
        for( final Provider one : PROVIDERS )
        {
            if( one.domains.contains( domain ) )
            {
                provider.setSelectedItem( one );
                return;
            }
        }
        imap.use( "imap." + domain, Security.SSL );
        smtp.use( "smtp." + domain, Security.SSL );
    }

    private MailServer smtpServer( )
    {
        return smtp.read( shared( ) ? imap : smtp );
    }

    private String folderName( )
    {
        final Object typed = folder.getEditor( ).getItem( );
        return typed == null || typed.toString( ).isBlank( ) ? "INBOX" : typed.toString( ).strip( );
    }

    private JButton test( final String label, final boolean receiving )
    {
        return button( label, ( ) ->
        {
            addressTyped( );
            check( receiving, !receiving, problem -> say( problem.isEmpty( ) ? "Funcionou: conexão, usuário e senha certos." : problem, problem.isEmpty( ) ) );
        } );
    }

    private void say( final String text, final boolean good )
    {
        status.setText( "<html>" + text.replace( "&", "&amp;" ).replace( "<", "&lt;" ).replace( "\n", "<br>" ) + "</html>" );
        status.setForeground( good ? new Color( 0x1B7A3D ) : new Color( 0xB3261E ) );
        pack( );
    }

    /** Tries the servers without freezing the window. @param then gets the problem, or "" */
    private void check( final boolean receiving, final boolean sending, final Consumer<String> then )
    {
        final MailServer in = receiving ? imap.read( imap ) : null;
        final MailServer out = sending ? smtpServer( ) : null;
        for( final MailServer one : new MailServer[ ] { in, out } )
        {
            if( one != null && ( one.host( ).isEmpty( ) || one.user( ).isEmpty( ) || one.password( ).isEmpty( ) ) )
            {
                then.accept( "Falta preencher servidor, usuário ou senha do " + ( one == in ? "IMAP." : "SMTP." ) );
                return;
            }
        }
        final String wanted = folderName( );
        buttons.forEach( b -> b.setEnabled( false ) );
        say( "Testando...", true );
        new SwingWorker<String, Void>( )
        {
            private final List<String> folders = new ArrayList<>( );

            @Override
            protected String doInBackground( )
            {
                if( in != null )
                {
                    try( Store store = in.openImap( ) )
                    {
                        for( final Folder one : store.getDefaultFolder( ).list( "*" ) )
                        {
                            if( ( one.getType( ) & Folder.HOLDS_MESSAGES ) != 0 )
                            {
                                folders.add( one.getFullName( ) );
                            }
                        }
                        if( !store.getFolder( wanted ).exists( ) )
                        {
                            return "IMAP: entrei na conta, mas não existe a pasta \"" + wanted + "\". Escolha uma na lista.";
                        }
                    }
                    catch( final MessagingException | RuntimeException e )
                    {
                        return "IMAP: " + explain( e, in );
                    }
                }
                if( out != null )
                {
                    try( Transport transport = out.openSmtp( ) )
                    {
                        return "";
                    }
                    catch( final MessagingException | RuntimeException e )
                    {
                        return "SMTP: " + explain( e, out );
                    }
                }
                return "";
            }

            @Override
            protected void done( )
            {
                buttons.forEach( b -> b.setEnabled( true ) );
                String problem;
                try
                {
                    problem = get( );
                }
                catch( final Exception e )
                {
                    problem = "Não consegui testar.";
                }
                if( !folders.isEmpty( ) )
                {
                    folder.setModel( new DefaultComboBoxModel<>( folders.toArray( String[ ]::new ) ) );
                    folder.setSelectedItem( wanted );
                }
                then.accept( problem );
            }
        }.execute( );
    }

    private void save( )
    {
        addressTyped( );
        final boolean receives = !onlySmtp.isSelected( );
        final boolean sends = !onlyImap.isSelected( );
        if( sends && !address.getText( ).strip( ).matches( "[^@\\s]+@[^@\\s]+" ) )
        {
            say( "Para enviar, preencha \"Seu e-mail\".", false );
            return;
        }
        check( receives, sends, problem ->
        {
            say( problem.isEmpty( ) ? " " : problem, false );
            if( problem.startsWith( "Falta" ) || !isDisplayable( ) )
            {
                return;
            }
            if( !problem.isEmpty( ) && JOptionPane.showConfirmDialog( this, problem + "\n\nSalvar mesmo assim?", TITLE, JOptionPane.YES_NO_OPTION,
                                                                      JOptionPane.WARNING_MESSAGE ) != JOptionPane.YES_OPTION )
            {
                return;
            }
            if( !keep( receives, sends ) )
            {
                return;
            }
            dispose( );
            changed.run( );
            if( problem.isEmpty( ) )
            {
                JOptionPane.showMessageDialog( null, receives ? "Pronto! Eu aviso quando chegar e-mail." : "Pronto! Para enviar: Assistente > Escrever e-mail.",
                                               TITLE, JOptionPane.INFORMATION_MESSAGE );
            }
        } );
    }

    /** @return false if the settings could not be written */
    boolean keep( final boolean receives, final boolean sends )
    {
        try
        {
            if( receives )
            {
                imap.read( imap ).save( config, MailServer.IMAP );
                config.set( "email.pasta", folderName( ) );
                config.set( "email.segundos", String.valueOf( seconds.getValue( ) ) );
            }
            if( sends )
            {
                smtpServer( ).save( config, MailServer.SMTP );
                config.set( "smtp.mesmaSenha", String.valueOf( shared( ) ) );
                config.set( "smtp.remetente", address.getText( ).strip( ) );
                config.set( "smtp.nome", name.getText( ).strip( ) );
            }
            config.set( "email.receber", String.valueOf( receives ) );
            config.set( "smtp.enviar", String.valueOf( sends ) );
            return true;
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.WARNING, "Could not save the e-mail settings", e );
            say( "Não consegui salvar.", false );
            return false;
        }
    }

    private void forget( )
    {
        try
        {
            config.set( "email.senha.windows", "" );
            config.set( "smtp.senha.windows", "" );
            config.set( "smtp.enviar", "false" );
            dispose( );
            changed.run( );
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "Could not save the e-mail settings", e );
            say( "Não consegui salvar.", false );
        }
    }

    /** What went wrong, for somebody who is filling in the settings. */
    static String explain( final Throwable error, final MailServer server )
    {
        log.log( Level.INFO, "E-mail server {0}: {1}", new Object[ ] { server, String.valueOf( error ) } );
        if( error instanceof AuthenticationFailedException )
        {
            return "o servidor recusou o usuário ou a senha. No Gmail, use uma senha de app.\n"
                   + "Contas Microsoft (Outlook, Hotmail, 365) não aceitam esse tipo de senha: para elas, deixe o Outlook clássico aberto.";
        }
        for( Throwable cause = error; cause != null; cause = cause.getCause( ) )
        {
            if( cause instanceof java.net.UnknownHostException )
            {
                return "não existe o servidor " + server.host( ) + ". Confira o endereço.";
            }
            if( cause instanceof javax.net.ssl.SSLException )
            {
                return "a conexão segura com " + server.host( ) + " na porta " + server.port( ) + " falhou. Confira se a porta combina com a segurança.";
            }
        }
        return "não deu certo com " + server.host( ) + " na porta " + server.port( ) + ". Confira o servidor, a porta e a segurança.";
    }

    private JButton button( final String label, final Runnable action )
    {
        final JButton button = new JButton( label );
        button.addActionListener( e -> action.run( ) );
        buttons.add( button );
        return button;
    }

    /** The fields of one server. */
    private final class ServerFields
    {
        private final String kind;
        private final JTextField host = new JTextField( );
        private final JSpinner port;
        private final JComboBox<Security> security = new JComboBox<>( Security.values( ) );
        private final JTextField user = new JTextField( );
        private final JPasswordField password = new JPasswordField( );
        private final JLabel kept = new JLabel( );
        /** The password already saved: used when the field is left empty. */
        private String saved = "";
        private boolean filling;

        ServerFields( final String kind )
        {
            this.kind = kind;
            port = new JSpinner( new SpinnerNumberModel( Security.SSL.port( kind ), 1, 65535, 1 ) );
            port.setEditor( new JSpinner.NumberEditor( port, "#" ) );
            security.addActionListener( e ->
            {
                if( !filling )
                {
                    port.setValue( chosen( ).port( kind ) );
                }
            } );
        }

        void addTo( final Form form )
        {
            final JPanel right = new JPanel( new BorderLayout( 6, 0 ) );
            right.add( new JLabel( "Porta" ), BorderLayout.WEST );
            right.add( port, BorderLayout.CENTER );
            final JPanel line = new JPanel( new BorderLayout( 8, 0 ) );
            line.add( host, BorderLayout.CENTER );
            line.add( right, BorderLayout.EAST );
            form.row( "Servidor", line );
            form.row( "Segurança", security );
            form.row( "Usuário", user );
            form.row( "Senha", password );
            form.row( "", kept );
        }

        void load( )
        {
            final MailServer server = MailServer.load( config, kind );
            use( config.get( kind + ".servidor", "" ), Security.of( config.get( kind + ".seguranca", "ssl" ) ) );
            port.setValue( Math.clamp( config.getInt( kind + ".porta", chosen( ).port( kind ) ), 1, 65535 ) );
            user.setText( config.get( kind + ".usuario", "" ) );
            saved = server == null ? "" : server.password( );
            kept.setText( saved.isEmpty( ) ? "Nenhuma senha guardada ainda" : "Já tem uma senha guardada: deixe em branco para manter" );
        }

        void use( final String server, final Security kindOfSecurity )
        {
            filling = true;
            host.setText( server );
            security.setSelectedItem( kindOfSecurity );
            port.setValue( kindOfSecurity.port( kind ) );
            filling = false;
        }

        private Security chosen( )
        {
            return (Security)security.getSelectedItem( );
        }

        /** @param login the fields to take the user and password from */
        MailServer read( final ServerFields login )
        {
            final String typed = new String( login.password.getPassword( ) );
            // Google shows its app passwords in four groups separated by spaces
            final String secret = typed.isEmpty( ) ? login.saved
                                  : typed.strip( ).matches( "([a-z]{4}\\s){3}[a-z]{4}" ) ? typed.replaceAll( "\\s", "" ) : typed;
            return new MailServer( host.getText( ).strip( ), (Integer)port.getValue( ), chosen( ), login.user.getText( ).strip( ), secret );
        }
    }

    /** Label on the left, field on the right. */
    private static final class Form extends JPanel
    {
        private static final long serialVersionUID = 1L;
        private int rows;

        Form( )
        {
            super( new GridBagLayout( ) );
        }

        void row( final String label, final Component field )
        {
            final GridBagConstraints place = new GridBagConstraints( );
            place.gridx = 0;
            place.gridy = rows++;
            place.insets = new Insets( 3, 4, 3, 8 );
            place.anchor = GridBagConstraints.LINE_START;
            add( new JLabel( label ), place );
            place.gridx = 1;
            place.weightx = 1;
            place.fill = field instanceof JButton ? GridBagConstraints.NONE : GridBagConstraints.HORIZONTAL;
            add( field, place );
        }

        /** This form at the top of a tab. */
        JPanel top( )
        {
            final JPanel tab = new JPanel( new BorderLayout( ) );
            tab.setBorder( BorderFactory.createEmptyBorder( 8, 6, 6, 6 ) );
            tab.add( this, BorderLayout.NORTH );
            return tab;
        }
    }
}
