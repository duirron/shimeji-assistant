package com.group_finity.mascot.notify;

import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Store;
import jakarta.mail.UIDFolder;

/**
 * Announces the new e-mails of an account, read directly from its server (IMAP), with no
 * e-mail program open. It only looks: the inbox is opened for reading only, so e-mails
 * stay unread and nothing is moved, sent or deleted.
 */
final class MailWatcher
{
    private static final Logger log = Logger.getLogger( MailWatcher.class.getName( ) );

    private final NotifyConfig config;
    private final MailServer server;
    private final String folder;
    private final int pollSeconds;
    private final NotificationCenter center;
    private final Thread thread = new Thread( this::run, "Shimeji e-mail watcher" );
    /** The last e-mail seen (-1 = none yet), and the numbering it belongs to. */
    private long last = -1;
    private long validity;

    MailWatcher( final NotifyConfig config, final MailServer server, final NotificationCenter center )
    {
        this.config = config;
        this.server = server;
        folder = config.get( "email.pasta", "INBOX" );
        this.center = center;
        pollSeconds = Math.max( 20, config.getInt( "email.segundos", 30 ) );
    }

    void start( )
    {
        thread.setDaemon( true );
        thread.start( );
    }

    void stop( )
    {
        thread.interrupt( );
    }

    private void run( )
    {
        boolean refused = false;
        while( true )
        {
            int wait = 60;
            try( Store store = server.openImap( ) )
            {
                log.info( "E-mail connected" );
                refused = false;
                while( true )
                {
                    look( store );
                    Thread.sleep( pollSeconds * 1000L );
                }
            }
            catch( final InterruptedException e )
            {
                return;
            }
            catch( final AuthenticationFailedException e )
            {
                log.warning( "The e-mail server refused the user or the password" );
                wait = 15 * 60;
                if( !refused )
                {
                    refused = true;
                    center.post( new Notification( "assistente", "O servidor de e-mail recusou a senha.",
                                                   "Botão direito > Assistente > Configurar e-mail.", null, 15 ) );
                }
            }
            catch( final MessagingException | RuntimeException e )
            {
                log.log( Level.INFO, "E-mail connection lost, trying again: {0}", e.toString( ) );
            }
            try
            {
                Thread.sleep( wait * 1000L );
            }
            catch( final InterruptedException e )
            {
                return;
            }
        }
    }

    private void look( final Store store ) throws MessagingException
    {
        try( Folder inbox = store.getFolder( folder ) )
        {
            inbox.open( Folder.READ_ONLY );
            final UIDFolder ids = (UIDFolder)inbox;
            if( last < 0 || ids.getUIDValidity( ) != validity )
            {
                validity = ids.getUIDValidity( );
                final int count = inbox.getMessageCount( );
                last = count == 0 ? 0 : ids.getUID( inbox.getMessage( count ) ); // only what comes from now on
                return;
            }
            for( final Message message : ids.getMessagesByUID( last + 1, UIDFolder.LASTUID ) )
            {
                // LASTUID always brings the last message, also when it is an old one
                if( message == null || ids.getUID( message ) <= last )
                {
                    continue;
                }
                last = ids.getUID( message );
                if( !message.isSet( Flags.Flag.SEEN ) )
                {
                    announce( message );
                }
            }
        }
    }

    private void announce( final Message message ) throws MessagingException
    {
        final MailBox.Mail mail = MailBox.read( message );
        MailBox.remember( mail );
        // The icon says it is an e-mail: the title is only who sent it, without the address
        final String name = mail.from( ).replaceFirst( "\\s*\\([^()]*@[^()]*\\)$", "" ).strip( );
        center.post( new Notification( "email", name.isEmpty( ) ? mail.from( ) : name, mail.title( ), ( ) -> mail.show( config ), 0 ) );
    }

    /** The text of an e-mail: its plain version, or the HTML one without the tags. */
    static String text( final Part part ) throws MessagingException, IOException
    {
        if( Part.ATTACHMENT.equalsIgnoreCase( part.getDisposition( ) ) )
        {
            return "";
        }
        if( part.isMimeType( "text/html" ) )
        {
            return withoutTags( String.valueOf( part.getContent( ) ) );
        }
        if( part.isMimeType( "text/*" ) )
        {
            return String.valueOf( part.getContent( ) ).strip( );
        }
        if( !part.isMimeType( "multipart/*" ) )
        {
            return "";
        }
        final Multipart parts = (Multipart)part.getContent( );
        final StringBuilder all = new StringBuilder( );
        for( int i = 0; i < parts.getCount( ); i++ )
        {
            final String one = text( parts.getBodyPart( i ) );
            if( one.isBlank( ) )
            {
                continue;
            }
            if( part.isMimeType( "multipart/alternative" ) )
            {
                return one; // the simplest version comes first
            }
            all.append( all.isEmpty( ) ? "" : "\n\n" ).append( one );
        }
        return all.toString( );
    }

    /** More than anybody reads in a notice; a giant e-mail would keep the computer busy. */
    private static final int MAX_HTML = 300_000;

    static String withoutTags( final String whole )
    {
        final String html = whole.length( ) > MAX_HTML ? whole.substring( 0, MAX_HTML ) : whole;
        return html.replaceAll( "(?is)<(script|style|head|title)\\b.*?</\\1>", "" )
                   .replaceAll( "\\s+", " " )
                   .replaceAll( "(?i)<br\\s*/?>|</(p|div|tr|li|h[1-6]|table)>", "\n" )
                   .replaceAll( "<[^>]*>", "" )
                   .replace( "&nbsp;", " " ).replace( "&lt;", "<" ).replace( "&gt;", ">" ).replace( "&quot;", "\"" ).replace( "&#39;", "'" )
                   .replace( "&amp;", "&" )
                   .replaceAll( "[ \\t\\u00a0]+", " " ).replaceAll( " ?\\n ?", "\n" ).replaceAll( "\\n{3,}", "\n\n" ).strip( );
    }
}
