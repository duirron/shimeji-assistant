package com.group_finity.mascot.notify;

import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.SwingUtilities;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;

/**
 * Shows notifications one after the other. Safe to call from any thread.
 *
 * The message is said by a shimeji that is on the screen, where it is: it stops and a
 * speech bubble appears next to it. Only when no shimeji is on the screen does a mascot
 * peek in from the edge of the screen instead.
 */
public final class NotificationCenter
{
    private static final Logger log = Logger.getLogger( NotificationCenter.class.getName( ) );

    /** Older messages are dropped beyond this, so a flood cannot keep the mascot busy for hours. */
    private static final int MAX_WAITING = 20;

    /** Picture of the peeking mascot for an image set (used only when no shimeji is on the screen). */
    private final Function<String, BufferedImage> imageForSet;
    private final Map<String, BufferedImage> images = new HashMap<>( );
    private final Deque<Notification> waiting = new ArrayDeque<>( );
    private boolean showing;

    /** The shimeji saying the messages; it stands still while it talks. */
    private Mascot speaker;

    public NotificationCenter( final Function<String, BufferedImage> imageForSet )
    {
        this.imageForSet = imageForSet;
    }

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
            if( speaker == null || speaker.getScreenBounds( ) == null )
            {
                releaseSpeaker( );
                speaker = findSpeaker( );
            }
            if( speaker != null )
            {
                speaker.setTalking( true );
                final Mascot talking = speaker;
                new SpeechBubble( next, waiting.size( ), ( ) -> talking.isAway( ) ? null : talking.getScreenBounds( ), this::showNext ).showBubble( );
            }
            else
            {
                // Nobody on the screen: a mascot peeks in from the edge of the screen
                new PeekWindow( image( firstImageSet( ) ), next, waiting.size( ), this::showNext ).showAnimated( );
            }
        }
        catch( final RuntimeException e )
        {
            log.log( Level.SEVERE, "Could not show notification", e );
            showing = false;
            releaseSpeaker( );
        }
    }

    private static Mascot findSpeaker( )
    {
        try
        {
            final Mascot mascot = Main.getInstance( ).getManager( ).findMessenger( );
            return mascot != null && mascot.getScreenBounds( ) != null ? mascot : null;
        }
        catch( final RuntimeException e )
        {
            log.log( Level.WARNING, "No shimeji to say the message", e );
            return null;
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

    private static String firstImageSet( )
    {
        final java.util.List<String> sets = Main.getInstance( ).getImageSets( );
        return sets.isEmpty( ) ? null : sets.get( 0 );
    }

    private BufferedImage image( final String imageSet )
    {
        return images.computeIfAbsent( imageSet == null ? "" : imageSet, key -> imageForSet.apply( imageSet ) );
    }
}
