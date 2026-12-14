package com.group_finity.mascot.notify;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;

/**
 * The shimeji asks a question with buttons, where it is, without taking the keyboard
 * (for example Claude Code asking "Posso rodar npm test?" with Sim / Não).
 */
public final class QuestionBubble
{
    private static final Logger log = Logger.getLogger( QuestionBubble.class.getName( ) );

    private QuestionBubble( )
    {
    }

    /**
     * @return the number of the button clicked, or -1 when nobody answered in time
     *         (or there is no shimeji on the screen)
     */
    public static CompletableFuture<Integer> ask( final String question, final List<String> options, final int seconds )
    {
        return ask( question, options, seconds, List.of( ) );
    }

    /**
     * @param cancelIn programs (such as "Code.exe"): if the user goes to one of them, the
     *                 bubble closes and -1 comes back, so the program can ask itself
     */
    public static CompletableFuture<Integer> ask( final String question, final List<String> options, final int seconds,
                                                  final List<String> cancelIn )
    {
        final CompletableFuture<Integer> result = new CompletableFuture<>( );
        SwingUtilities.invokeLater( ( ) ->
        {
            try
            {
                show( question, options, seconds, cancelIn, result );
            }
            catch( final RuntimeException e )
            {
                log.log( Level.WARNING, "Could not ask the question", e );
                result.complete( -1 );
            }
        } );
        return result.completeOnTimeout( -1, seconds + 5L, TimeUnit.SECONDS );
    }

    private static void show( final String question, final List<String> options, final int seconds, final List<String> cancelIn,
                              final CompletableFuture<Integer> result )
    {
        final Mascot mascot = Main.getInstance( ).getManager( ).findMessenger( );
        if( mascot == null || mascot.getScreenBounds( ) == null )
        {
            result.complete( -1 );
            return;
        }
        mascot.setTalking( true );
        final ChatWindow chat = new ChatWindow( ( ) -> mascot.isAway( ) ? null : mascot.getScreenBounds( ) );
        final Timer timeout = new Timer( seconds * 1000, null );
        final Runnable close = ( ) ->
        {
            timeout.stop( );
            chat.dispose( );
            mascot.setTalking( false );
        };
        timeout.addActionListener( e ->
        {
            close.run( );
            result.complete( -1 );
        } );
        timeout.setRepeats( false );
        chat.choose( question, options, index ->
        {
            close.run( );
            result.complete( index );
        } );
        chat.openWithoutFocus( );
        timeout.start( );
        if( !cancelIn.isEmpty( ) )
        {
            final Timer watch = new Timer( 500, null );
            watch.addActionListener( e ->
            {
                if( result.isDone( ) )
                {
                    watch.stop( );
                }
                else if( ForegroundApp.isAnyOf( cancelIn ) )
                {
                    watch.stop( );
                    close.run( );
                    result.complete( -1 );
                }
            } );
            watch.start( );
        }
        // If the caller gave up (its own timeout), close the bubble too
        result.whenComplete( ( value, error ) -> SwingUtilities.invokeLater( ( ) ->
        {
            if( chat.isDisplayable( ) )
            {
                close.run( );
            }
        } ) );
    }
}
