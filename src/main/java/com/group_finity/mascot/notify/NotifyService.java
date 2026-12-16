package com.group_finity.mascot.notify;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.imageio.ImageIO;

import com.sun.jna.Platform;

/**
 * Starts the notification feature: the mascot that peeks in to tell the user about
 * new e-mails, upcoming events, intranet notifications and messages from other
 * programs. Failures here are logged and never stop Shimeji-ee itself.
 */
public final class NotifyService
{
    private static final Logger log = Logger.getLogger( NotifyService.class.getName( ) );

    private static NotifyService instance;

    private NotificationCenter center;
    private NotifyServer server;
    private NextcloudWatcher nextcloud;
    private OutlookWatcher outlook;

    private NotifyConfig settings;
    private MailWatcher mail;
    private WhatsAppWatcher whatsapp;

    private NotifyService( )
    {
    }

    /**
     * @param imageSet the first active image set, whose picture is used for the peeking mascot
     */
    public static synchronized void start( final String imageSet )
    {
        if( instance != null )
        {
            return;
        }
        instance = new NotifyService( );
        instance.startAll( imageSet );
    }

    public static synchronized void stop( )
    {
        if( instance != null )
        {
            instance.stopAll( );
            instance = null;
        }
    }

    /** Lets Shimeji-ee itself post a message, or null if the feature is not running. */
    public static synchronized NotificationCenter center( )
    {
        return instance == null ? null : instance.center;
    }

    private void startAll( final String imageSet )
    {
        final NotifyConfig config;
        try
        {
            config = NotifyConfig.load( );
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.SEVERE, "Notifications disabled: could not read their settings", e );
            return;
        }

        // The peeking mascot is the character of the shimeji delivering the message
        // (or of the first image set when none is on the screen), unless peek.image says otherwise
        final String configuredImage = config.get( "peek.image", "" );
        center = new NotificationCenter( set -> loadMascotImage( configuredImage, set != null ? set : imageSet ) );
        final int seconds = config.getInt( "peek.seconds", 15 );

        if( config.getBoolean( "api.enabled", true ) )
        {
            try
            {
                server = new NotifyServer( config.getInt( "api.port", 47321 ), config.getToken( ), center, seconds );
                server.start( );
            }
            catch( final IOException | RuntimeException e )
            {
                log.log( Level.SEVERE, "Notification API not started (is the port in use?)", e );
            }
        }

        if( config.getBoolean( "outlook.enabled", true ) && OutlookWatcher.isSupported( ) )
        {
            try
            {
                outlook = new OutlookWatcher( config, center );
                outlook.start( );
            }
            catch( final IOException | RuntimeException e )
            {
                log.log( Level.SEVERE, "Outlook watcher not started", e );
            }
        }

        if( config.getBoolean( "nextcloud.enabled", false ) )
        {
            if( NextcloudWatcher.isConfigured( config ) )
            {
                nextcloud = new NextcloudWatcher( config, center );
                nextcloud.start( );
            }
            else
            {
                log.warning( "Nextcloud notifications are enabled but nextcloud.url, nextcloud.user or nextcloud.appPassword is empty" );
            }
        }

        settings = config;
        startMail( );
        startWhatsApp( );

        Runtime.getRuntime( ).addShutdownHook( new Thread( NotifyService::stop, "Shimeji notify shutdown" ) );
    }

    /** (Re)starts the e-mail watcher with the account in the settings, if there is one. */
    private void startMail( )
    {
        if( mail != null )
        {
            mail.stop( );
            mail = null;
        }
        final MailServer inbox = Platform.isWindows( ) && settings.getBoolean( "email.receber", true ) ? MailServer.load( settings, MailServer.IMAP ) : null;
        if( inbox != null )
        {
            mail = new MailWatcher( settings, inbox, center );
            mail.start( );
        }
    }

    private void startWhatsApp( )
    {
        if( whatsapp != null )
        {
            whatsapp.stop( );
            whatsapp = null;
        }
        if( !Platform.isWindows( ) || !settings.getBoolean( "whatsapp.avisar", false ) )
        {
            return;
        }
        try
        {
            whatsapp = new WhatsAppWatcher( settings, center );
            whatsapp.start( );
            if( settings.getBoolean( "whatsapp.esconderDoWindows", true ) )
            {
                WhatsAppWatcher.setBanner( false );
            }
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "WhatsApp watcher not started", e );
        }
    }

    /** Menu: the e-mail account to watch. Swing thread. */
    public static void setupMail( )
    {
        final NotifyService service = running( );
        if( service != null )
        {
            MailSetup.ask( service.settings, ( ) ->
            {
                synchronized( NotifyService.class )
                {
                    service.startMail( );
                }
            } );
        }
    }

    /** Whether there is a server to send e-mails (SMTP). */
    public static boolean canSendMail( )
    {
        final NotifyService service = running( );
        return service != null && Platform.isWindows( ) && MailCompose.isReady( service.settings );
    }

    /** Menu: writes a new e-mail. */
    public static void writeMail( )
    {
        final NotifyService service = running( );
        if( service != null )
        {
            MailCompose.open( service.settings, null );
        }
    }

    // ---- asked to the shimeji; the first three talk to the e-mail server and take a few seconds

    private static final String NOT_READY = "Os avisos não estão ligados.";

    public static String mailNews( )
    {
        final NotifyService service = running( );
        return service == null ? NOT_READY : MailBox.news( service.settings );
    }

    public static String showLastMail( )
    {
        final NotifyService service = running( );
        return service == null ? NOT_READY : MailBox.showLast( service.settings );
    }

    /** Opens the answer to the last e-mail with this text; the user sends it. */
    public static String answerMail( final String text )
    {
        final NotifyService service = running( );
        return service == null ? NOT_READY : MailBox.answer( service.settings, text );
    }

    /** Opens a new e-mail, with what was already said about it. */
    public static String writeMail( final String to, final String text )
    {
        if( !canSendMail( ) )
        {
            return "Para eu escrever emails, ligue o envio (SMTP) em Configurar e-mail.";
        }
        MailCompose.open( running( ).settings, null, to, text );
        return "Abri o email. Confira e clique em Enviar.";
    }

    public static boolean isWhatsAppOn( )
    {
        final NotifyService service = running( );
        return service != null && service.settings.getBoolean( "whatsapp.avisar", false );
    }

    /** Menu: say who wrote on WhatsApp, or not. */
    public static synchronized void setWhatsAppOn( final boolean on )
    {
        final NotifyService service = running( );
        if( service == null )
        {
            return;
        }
        try
        {
            service.settings.set( "whatsapp.avisar", String.valueOf( on ) );
            service.startWhatsApp( );
            if( !on )
            {
                WhatsAppWatcher.setBanner( true ); // nobody else tells about the messages now
            }
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "Could not save whatsapp.avisar", e );
        }
    }

    private static synchronized NotifyService running( )
    {
        return instance == null || instance.settings == null ? null : instance;
    }

    private void stopAll( )
    {
        if( mail != null )
        {
            mail.stop( );
        }
        if( whatsapp != null )
        {
            whatsapp.stop( );
            if( settings.getBoolean( "whatsapp.esconderDoWindows", true ) )
            {
                WhatsAppWatcher.setBanner( true ); // with the mascot closed, Windows tells about the messages again
            }
        }
        if( server != null )
        {
            server.stop( );
        }
        if( outlook != null )
        {
            outlook.stop( );
        }
        if( nextcloud != null )
        {
            nextcloud.stop( );
        }
    }

    /** The picture (shime1.png) of an image set, for a peeking mascot. */
    public static BufferedImage mascotImage( final String imageSet )
    {
        return loadMascotImage( "", imageSet );
    }

    private static BufferedImage loadMascotImage( final String configured, final String imageSet )
    {
        final String path = !configured.isEmpty( ) ? configured : "img/" + imageSet + "/shime1.png";
        try
        {
            final BufferedImage image = ImageIO.read( new File( path ) );
            if( image != null )
            {
                return image;
            }
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.WARNING, "Could not load the peeking mascot image " + path, e );
        }
        return placeholder( );
    }

    /** A plain round face, used when no mascot image can be loaded. */
    private static BufferedImage placeholder( )
    {
        final BufferedImage image = new BufferedImage( 128, 128, BufferedImage.TYPE_INT_ARGB );
        final Graphics2D g = image.createGraphics( );
        g.setRenderingHint( RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON );
        g.setColor( Color.WHITE );
        g.fillOval( 8, 8, 112, 112 );
        g.setColor( Color.DARK_GRAY );
        g.setStroke( new BasicStroke( 3 ) );
        g.drawOval( 8, 8, 112, 112 );
        g.fillOval( 38, 52, 10, 14 );
        g.dispose( );
        return image;
    }
}
