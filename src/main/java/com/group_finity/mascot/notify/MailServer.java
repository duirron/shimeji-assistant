package com.group_finity.mascot.notify;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.Locale;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.sun.jna.platform.win32.Crypt32Util;

import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.Transport;

/**
 * How to reach one mail server: the one that receives (IMAP, settings "email.*") or the one that
 * sends (SMTP, settings "smtp.*"). The password is kept protected by Windows.
 */
record MailServer( String host, int port, Security security, String user, String password )
{
    private static final Logger log = Logger.getLogger( MailServer.class.getName( ) );

    static final String IMAP = "email";
    static final String SMTP = "smtp";

    enum Security
    {
        SSL( "SSL/TLS (recomendado)", 993, 465 ),
        STARTTLS( "STARTTLS", 143, 587 ),
        NENHUMA( "Nenhuma (a senha vai aberta pela rede)", 143, 25 );

        private final String label;
        private final int imapPort;
        private final int smtpPort;

        Security( final String label, final int imapPort, final int smtpPort )
        {
            this.label = label;
            this.imapPort = imapPort;
            this.smtpPort = smtpPort;
        }

        /** The usual port of this kind of connection. */
        int port( final String kind )
        {
            return kind.equals( SMTP ) ? smtpPort : imapPort;
        }

        @Override
        public String toString( )
        {
            return label;
        }

        static Security of( final String name )
        {
            for( final Security one : values( ) )
            {
                if( one.name( ).equalsIgnoreCase( name.strip( ) ) )
                {
                    return one;
                }
            }
            return SSL;
        }
    }

    /** The server in the settings, or null when it is not set up. @param kind IMAP or SMTP */
    static MailServer load( final NotifyConfig config, final String kind )
    {
        final String host = config.get( kind + ".servidor", "" );
        final String user = config.get( kind + ".usuario", "" );
        final String sealed = config.get( kind + ".senha.windows", "" );
        if( host.isEmpty( ) || user.isEmpty( ) || sealed.isEmpty( ) )
        {
            return null;
        }
        try
        {
            final byte[ ] password = Crypt32Util.cryptUnprotectData( Base64.getDecoder( ).decode( sealed ) );
            final Security security = Security.of( config.get( kind + ".seguranca", "ssl" ) );
            return new MailServer( host, config.getInt( kind + ".porta", security.port( kind ) ), security, user, new String( password, StandardCharsets.UTF_8 ) );
        }
        catch( final RuntimeException e )
        {
            log.warning( "The e-mail password cannot be read on this computer: set the e-mail up again" );
            return null;
        }
    }

    void save( final NotifyConfig config, final String kind ) throws IOException
    {
        config.set( kind + ".servidor", host );
        config.set( kind + ".porta", String.valueOf( port ) );
        config.set( kind + ".seguranca", security.name( ).toLowerCase( Locale.ROOT ) );
        config.set( kind + ".usuario", user );
        config.set( kind + ".senha.windows",
                    Base64.getEncoder( ).encodeToString( Crypt32Util.cryptProtectData( password.getBytes( StandardCharsets.UTF_8 ) ) ) );
    }

    Store openImap( ) throws MessagingException
    {
        final Store store = session( "imap" ).getStore( "imap" );
        store.connect( host, port, user, password );
        return store;
    }

    Transport openSmtp( ) throws MessagingException
    {
        final Transport transport = session( "smtp" ).getTransport( "smtp" );
        transport.connect( host, port, user, password );
        return transport;
    }

    private Session session( final String protocol )
    {
        final String prefix = "mail." + protocol + ".";
        final Properties settings = new Properties( );
        settings.put( prefix + "connectiontimeout", "15000" );
        settings.put( prefix + "timeout", "30000" );
        settings.put( prefix + "writetimeout", "30000" );
        if( protocol.equals( "imap" ) )
        {
            settings.put( prefix + "peek", "true" ); // reading does not mark as read
        }
        else
        {
            settings.put( prefix + "auth", "true" );
            settings.put( prefix + "localhost", "localhost" ); // looking up this computer's name is slow, and it is nobody's business
        }
        if( security != Security.NENHUMA )
        {
            if( security == Security.SSL )
            {
                settings.put( prefix + "ssl.enable", "true" );
            }
            else
            {
                settings.put( prefix + "starttls.enable", "true" );
                settings.put( prefix + "starttls.required", "true" ); // never goes on without it
            }
            settings.put( prefix + "ssl.checkserveridentity", "true" );
            try
            {
                settings.put( prefix + "ssl.socketFactory", WindowsTrust.sockets( ) );
            }
            catch( final GeneralSecurityException | IOException e )
            {
                log.log( Level.WARNING, "Only the certificates Java knows will be accepted", e );
            }
        }
        return Session.getInstance( settings );
    }

    /** Without the password: records print everything. */
    @Override
    public String toString( )
    {
        return host + ":" + port + " " + security.name( );
    }
}
