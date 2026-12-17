package com.group_finity.mascot.notify;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

import com.group_finity.mascot.Mascot;

/**
 * Shows notifications one after the other. Safe to call from any thread.
 *
 * The message is said by a shimeji that is on the screen, where it is: it stops and a
 * speech bubble appears next to it. With no shimeji on the screen, it falls in from the top
 * already saying it (see {@link Messenger}).
 */
public final class NotificationCenter
{
    private static final Logger log = Logger.getLogger( NotificationCenter.class.getName( ) );

    /** Older messages are dropped beyond this, so a flood cannot keep the mascot busy for hours. */
    private static final int MAX_WAITING = 20;

    private final Deque<Notification> waiting = new ArrayDeque<>( );
    private boolean showing;

    /** The shimeji saying the messages; it stands still while it talks. */
    private Mascot speaker;

    /** Focus mode: messages wait here, except the assistant's own answers and personal messages. */
    private final Deque<Notification> held = new ArrayDeque<>( );
    private boolean holding;

    /** Starts or ends focus mode; when it ends, the messages kept meanwhile are said. Swing thread. */
    public void setHolding( final boolean hold )
    {
        holding = hold;
        if( !hold )
        {
            waiting.addAll( held );
            held.clear( );
            while( waiting.size( ) > MAX_WAITING ) // after a long focus, only the newest ones
            {
                waiting.removeFirst( );
            }
            if( !showing )
            {
                showNext( );
            }
        }
    }

    /** How many messages focus mode is keeping. Swing thread. */
    public int heldCount( )
    {
        return held.size( );
    }

    private static boolean passesFocus( final Notification notification )
    {
        return switch( notification.source( ) )
        {
            case "assistente", "lembrete", "mensagem", "trava" -> true;
            default -> false;
        };
    }

    public void post( final Notification notification )
    {
        log.log( Level.INFO, "Notification from {0}: {1}", new Object[ ] { notification.source( ), notification.title( ) } );
        SwingUtilities.invokeLater( ( ) ->
        {
            if( holding && !passesFocus( notification ) )
            {
                held.add( notification );
                return;
            }
            waiting.add( notification );
            while( waiting.size( ) > MAX_WAITING )
            {
                waiting.removeFirst( );
            }
            if( !showing )
            {
                showNext( );
            }
        } );
    }

    private void showNext( )
    {
        final Notification next = waiting.poll( );
        if( next == null )
        {
            showing = false;
            releaseSpeaker( );
            return;
        }
        showing = true;
        try
        {
            if( speaker == null || speaker.isAway( ) || speaker.getScreenBounds( ) == null )
            {
                releaseSpeaker( );
                speaker = Messenger.find( );
            }
            if( speaker == null )
            {
                waiting.addFirst( next ); // still opening, or changing the character
                final Timer later = new Timer( 5000, e -> showNext( ) );
                later.setRepeats( false );
                later.start( );
                return;
            }
            speaker.setTalking( true );
            speaker.gesture( next.gesture( ), false );
            final Mascot talking = speaker;
            new SpeechBubble( next, waiting.size( ), ( ) -> Messenger.where( talking ), this::showNext ).showBubble( );
        }
        catch( final RuntimeException e )
        {
            log.log( Level.SEVERE, "Could not show notification", e );
            showing = false;
            releaseSpeaker( );
        }
    }

    /** All messages said: the shimeji goes on with what it was doing. */
    private void releaseSpeaker( )
    {
        if( speaker != null )
        {
            speaker.setTalking( false );
            speaker = null;
        }
    }
}
