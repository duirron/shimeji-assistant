package com.group_finity.mascot.notify;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import jakarta.mail.Address;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.FetchProfile;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Store;
import jakarta.mail.internet.InternetAddress;

/**
 * The e-mails asked to the shimeji: what is new, show the last one, answer it. Like
 * {@link MailWatcher}, it only looks: nothing is marked as read.
 */
final class MailBox
{
    private static final Logger log = Logger.getLogger( MailBox.class.getName( ) );
    private static final int MAX_TEXT = 60_000;
    /** How far back the new ones are looked for. */
    private static final int RECENT = 60;
    private static final int NAMED = 4;

    /** One e-mail, already read from the server. */
    record Mail( String from, String subject, String when, MailCompose.Original original )
    {
        String title( )
        {
            return subject.isEmpty( ) ? "(sem assunto)" : subject;
        }

        void show( final NotifyConfig config )
        {
            MailWindow.show( from, subject, when, original.text( ), null, !MailCompose.isReady( config ) ? null : ( ) -> MailCompose.open( config, original ) );
        }
    }

    /** The last one announced or shown: the one that "responde o email" answers. */
    private static volatile Mail last;

    private MailBox( )
    {
    }

    static void remember( final Mail mail )
    {
        last = mail;
    }

    private interface Look
    {
        String at( Folder inbox ) throws MessagingException;
    }

    /** Opens the inbox for a question. Takes a few seconds. */
    private static String look( final NotifyConfig config, final Look look )
    {
        final MailServer server = MailServer.load( config, MailServer.IMAP );
        if( server == null )
        {
            return "O seu email ainda não está configurado. Botão direito > Assistente > Configurar e-mail.";
        }
        try( Store store = server.openImap( ); Folder inbox = store.getFolder( config.get( "email.pasta", "INBOX" ) ) )
        {
            inbox.open( Folder.READ_ONLY );
            return look.at( inbox );
        }
        catch( final AuthenticationFailedException e )
        {
            return "O servidor de e-mail recusou a senha. Botão direito > Assistente > Configurar e-mail.";
        }
        catch( final MessagingException | RuntimeException e )
        {
            log.log( Level.INFO, "Could not look at the e-mails: {0}", e.toString( ) );
            return "Não consegui falar com o servidor de e-mail agora.";
        }
    }

    static String news( final NotifyConfig config )
    {
        return look( config, inbox ->
        {
            final int unread = inbox.getUnreadMessageCount( );
            if( unread == 0 )
            {
                return "Nenhum email novo.";
            }
            final int count = inbox.getMessageCount( );
            final Message[ ] recent = inbox.getMessages( Math.max( 1, count - RECENT + 1 ), count );
            final FetchProfile wanted = new FetchProfile( );
            wanted.add( FetchProfile.Item.ENVELOPE );
            wanted.add( FetchProfile.Item.FLAGS );
            inbox.fetch( recent, wanted );
            final List<String> lines = new ArrayList<>( );
            for( int i = recent.length - 1; i >= 0 && lines.size( ) < NAMED; i-- )
            {
                if( !recent[ i ].isSet( Flags.Flag.SEEN ) )
                {
                    final String subject = recent[ i ].getSubject( );
                    lines.add( "• " + shortSender( recent[ i ] ) + ": " + ( subject == null || subject.isBlank( ) ? "(sem assunto)" : subject ) );
                }
            }
            final String total = unread == 1 ? "Você tem 1 email não lido." : "Você tem " + unread + " emails não lidos.";
            return lines.isEmpty( ) ? total + " Nenhum é recente." : total + ( unread > lines.size( ) ? " Os mais novos:\n" : "\n" ) + String.join( "\n", lines );
        } );
    }

    static String showLast( final NotifyConfig config )
    {
        return look( config, inbox ->
        {
            final Mail mail = newest( inbox );
            if( mail == null )
            {
                return "A caixa de entrada está vazia.";
            }
            last = mail;
            mail.show( config );
            return "O último é de " + mail.from( ) + ".";
        } );
    }

    /** Opens the answer already written; whoever asked checks it and sends it. */
    static String answer( final NotifyConfig config, final String text )
    {
        if( !MailCompose.isReady( config ) )
        {
            return "Para eu escrever emails, ligue o envio (SMTP) em Configurar e-mail.";
        }
        final String problem = last != null ? null : look( config, inbox ->
        {
            last = newest( inbox );
            return last == null ? "A caixa de entrada está vazia." : null;
        } );
        final Mail mail = last;
        if( problem != null || mail == null )
        {
            return problem;
        }
        MailCompose.open( config, mail.original( ), "", text );
        return "Resposta para " + mail.from( ) + " sobre \"" + mail.title( ) + "\". Confira e clique em Enviar.";
    }

    private static Mail newest( final Folder inbox ) throws MessagingException
    {
        final int count = inbox.getMessageCount( );
        return count == 0 ? null : read( inbox.getMessage( count ) );
    }

    static Mail read( final Message message ) throws MessagingException
    {
        final String subject = message.getSubject( ) == null ? "" : message.getSubject( );
        final String when = message.getReceivedDate( ) == null ? "" : new SimpleDateFormat( "dd/MM/yyyy HH:mm" ).format( message.getReceivedDate( ) );
        String text;
        try
        {
            text = MailWatcher.text( message );
        }
        catch( final IOException | MessagingException | RuntimeException e )
        {
            log.log( Level.INFO, "Could not read the text of an e-mail: {0}", e.toString( ) );
            text = "(não consegui ler o texto deste e-mail)";
        }
        final String body = text.length( ) > MAX_TEXT ? text.substring( 0, MAX_TEXT ) + "\n[...]" : text;
        final Address[ ] answerTo = message.getReplyTo( );
        final String[ ] id = message.getHeader( "Message-ID" );
        return new Mail( sender( message ), subject, when, new MailCompose.Original(
                answerTo == null || answerTo.length == 0 ? "" : InternetAddress.toUnicodeString( answerTo ), subject, id == null ? "" : id[ 0 ], body ) );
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

    private static String shortSender( final Message message ) throws MessagingException
    {
        final Address[ ] from = message.getFrom( );
        return from != null && from.length > 0 && from[ 0 ] instanceof final InternetAddress address && address.getPersonal( ) != null
                ? address.getPersonal( ) : sender( message );
    }
}
