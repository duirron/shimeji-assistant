package com.group_finity.mascot.notify;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.logging.Level;
import java.util.logging.Logger;

import jakarta.mail.Address;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Store;
import jakarta.mail.UIDFolder;
import jakarta.mail.internet.InternetAddress;

/**
 * Announces the new e-mails of an account, read directly from its server (IMAP), with no
 * e-mail program open. It only looks: the inbox is opened for reading only, so e-mails
 * stay unread and nothing is moved, sent or deleted.
 */
final class MailWatcher
{
    private static final Logger log = Logger.getLogger( MailWatcher.class.getName( ) );

    private static final int MAX_TEXT = 60_000;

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
        final String from = sender( message );
        final String subject = message.getSubject( ) == null ? "" : message.getSubject( );
        final String when = message.getReceivedDate( ) == null ? "" : new SimpleDateFormat( "dd/MM/yyyy HH:mm" ).format( message.getReceivedDate( ) );
        String text;
        try
        {
            text = text( message );
        }
        catch( final IOException | MessagingException | RuntimeException e )
        {
            log.log( Level.INFO, "Could not read the text of an e-mail: {0}", e.toString( ) );
            text = "(não consegui ler o texto deste e-mail)";
        }
        final String body = text.length( ) > MAX_TEXT ? text.substring( 0, MAX_TEXT ) + "\n[...]" : text;
        final Address[ ] answerTo = message.getReplyTo( );
        final String[ ] id = message.getHeader( "Message-ID" );
        final MailCompose.Original original = new MailCompose.Original( answerTo == null || answerTo.length == 0 ? "" : InternetAddress.toUnicodeString( answerTo ),
                                                                        subject, id == null ? "" : id[ 0 ], body );
        center.post( new Notification( "email", "Email novo de " + from, ( subject.isEmpty( ) ? "(sem assunto)" : subject ) + "\n(clique para ver mais)",
                                       ( ) -> MailWindow.show( from, subject, when, body, null, !MailCompose.isReady( config ) ? null : ( ) -> MailCompose.open( config, original ) ), 0 ) );
    }

    private static String sender( final Message message ) throws MessagingException
    {
        final Address[ ] from = message.getFrom( );
        if( from == null || from.length == 0 )
        {
            return "remetente desconhecido";
        }
        if( from[ 0 ] instanceof final InternetAddress address )
        {
            return address.getPersonal( ) == null ? address.getAddress( ) : address.getPersonal( ) + " (" + address.getAddress( ) + ")";
        }
        return from[ 0 ].toString( );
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

    static String withoutTags( final String html )
    {
        return html.replaceAll( "(?is)<(script|style|head|title)\\b.*?</\\1>", "" )
                   .replaceAll( "\\s+", " " )
                   .replaceAll( "(?i)<br\\s*/?>|</(p|div|tr|li|h[1-6]|table)>", "\n" )
                   .replaceAll( "<[^>]*>", "" )
                   .replace( "&nbsp;", " " ).replace( "&lt;", "<" ).replace( "&gt;", ">" ).replace( "&quot;", "\"" ).replace( "&#39;", "'" )
                   .replace( "&amp;", "&" )
                   .replaceAll( "[ \\t\\u00a0]+", " " ).replaceAll( " ?\\n ?", "\n" ).replaceAll( "\\n{3,}", "\n\n" ).strip( );
    }
}
