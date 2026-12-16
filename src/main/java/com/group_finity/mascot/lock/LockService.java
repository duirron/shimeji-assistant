package com.group_finity.mascot.lock;

import java.awt.Point;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.notify.ChatWindow;
import com.group_finity.mascot.notify.NotifyService;
import com.group_finity.mascot.win.jna.Kernel32;
import com.group_finity.mascot.win.jna.LASTINPUTINFO;
import com.group_finity.mascot.win.jna.RECT;
import com.group_finity.mascot.win.jna.User32;
import com.sun.jna.Platform;

/**
 * Password lock: after some minutes without mouse or keyboard, when the user comes
 * back, the shimeji asks for the password in its speech bubble. A wrong answer makes it
 * hold the mouse cursor for a while, then it asks again. Set up from the right-click
 * menu, as a conversation with the shimeji. Windows only.
 *
 * It is a playful guard, not real security: the keyboard keeps working and
 * Ctrl+Alt+Del always frees the cursor. Use Windows+L to really lock the computer.
 */
public final class LockService
{
    private static final Logger log = Logger.getLogger( LockService.class.getName( ) );

    /** Input this recent means the user is back. */
    private static final long BACK_MILLIS = 3_000;

    private static boolean started = false;
    /** The idle time was reached; the next input asks for the password. */
    private static volatile boolean armed = false;
    /** A conversation (password question or set-up) is on the screen. */
    private static volatile boolean busy = false;

    private static ChatWindow chat;
    private static Mascot messenger;
    private static Timer holdTimer;

    private LockService( )
    {
    }

    public static boolean isSupported( )
    {
        return Platform.isWindows( );
    }

    public static boolean isEnabled( )
    {
        return LockSettings.isEnabled( );
    }

    public static boolean hasPassword( )
    {
        return LockSettings.hasPassword( );
    }

    /** True while the password is asked or the lock is set up: voice and remote commands wait. */
    public static boolean isBusy( )
    {
        return busy;
    }

    /** The user's name as set up for the lock, or an empty string. */
    public static String userName( )
    {
        return LockSettings.name( );
    }

    public static void setEnabled( final boolean enabled )
    {
        LockSettings.setEnabled( enabled );
    }

    /** Starts watching for the user being away. */
    public static synchronized void start( )
    {
        if( started || !isSupported( ) )
        {
            return;
        }
        started = true;
        Runtime.getRuntime( ).addShutdownHook( new Thread( LockService::releaseCursor, "Shimeji lock cursor release" ) );

        final Thread watcher = new Thread( LockService::watch, "Shimeji idle watcher" );
        watcher.setDaemon( true );
        watcher.start( );
    }

    private static void watch( )
    {
        while( true )
        {
            try
            {
                Thread.sleep( 1000 );
                if( !LockSettings.isEnabled( ) )
                {
                    armed = false;
                    continue;
                }
                final long idle = idleMillis( );
                if( idle >= LockSettings.idleMinutes( ) * 60_000L )
                {
                    if( !armed )
                    {
                        log.info( "Idle time reached: the password will be asked when the user comes back" );
                    }
                    armed = true;
                }
                else if( armed && idle < BACK_MILLIS && !busy )
                {
                    if( WindowsSession.isLocked( ) )
                    {
                        continue; // that was the password of Windows being typed: ours comes after it
                    }
                    armed = false;
                    SwingUtilities.invokeLater( LockService::challenge );
                }
            }
            catch( final InterruptedException e )
            {
                Thread.currentThread( ).interrupt( );
                return;
            }
            catch( final RuntimeException | LinkageError e )
            {
                log.log( Level.WARNING, "Idle watcher error", e );
            }
        }
    }

    /** Milliseconds since the last mouse or keyboard input. */
    public static long idleMillis( )
    {
        final LASTINPUTINFO info = new LASTINPUTINFO( );
        if( !User32.INSTANCE.GetLastInputInfo( info ) )
        {
            return 0;
        }
        // Both are GetTickCount values, which wrap around: subtract as unsigned 32-bit numbers
        return ( Kernel32.INSTANCE.GetTickCount( ) - info.dwTime ) & 0xFFFFFFFFL;
    }

    // ---------------------------------------------------------------- password question

    private static void challenge( )
    {
        if( busy )
        {
            return;
        }
        busy = true;
        log.info( "The user is back: asking for the password" );
        // Only this bubble on the screen: another one (the assistant asking something) would fight
        // it for the keyboard, which the lock keeps for the password alone
        com.group_finity.mascot.assistant.Assistant.yieldToLock( );
        openChat( null );
        askPassword( );
    }

    private static void askPassword( )
    {
        final String name = LockSettings.name( );
        final String who = name.isEmpty( ) ? "o dono deste computador" : name;
        chat.ask( "Você não parece " + ( name.isEmpty( ) ? who : "o " + who ) + ". Me fala a senha aí!", true, "", answer ->
        {
            focusKeeper.stop( );
            if( LockSettings.checkPassword( answer ) )
            {
                BLOCKER.stop( );
                chat.say( name.isEmpty( ) ? "Ah, é você! Pode passar." : "Ah, é você, " + name + "! Pode passar." );
                later( 2500, LockService::finish );
                later( 3000, com.group_finity.mascot.assistant.Alarm::rightPassword );
            }
            else
            {
                com.group_finity.mascot.assistant.Alarm.wrongPassword( );
                holdCursor( );
            }
        } );

        // Locked: nothing works but typing the password in the bubble (no mouse, no shortcuts),
        // and the bubble takes the focus back if anything else gets it
        BLOCKER.start( InputBlocker.Mode.PASSWORD, com.sun.jna.Native.getComponentPointer( chat ) );
        lastKeyboard = System.currentTimeMillis( );
        windowsLocked = false;
        focusKeeper.start( );
    }

    /** The last time the bubble could be typed in. */
    private static long lastKeyboard;
    private static boolean windowsLocked;
    /** Without the keyboard for this long, a new bubble is made. */
    private static final long NEW_BUBBLE_MILLIS = 3_000;
    /** And after this long everything is given back, so the user can at least click. */
    private static final long GIVE_UP_MILLIS = 12_000;
    private static boolean newBubbleMade;

    /** While the password is asked, keeps the keyboard focus in the bubble. */
    private static final Timer focusKeeper = new Timer( 400, e -> keepKeyboard( ) );

    private static void keepKeyboard( )
    {
        if( chat == null )
        {
            return;
        }
        if( WindowsSession.isLocked( ) )
        {
            // The lock screen of Windows is on: no holding anything, it needs the keyboard
            if( !windowsLocked )
            {
                log.info( "Windows was locked while the password was asked: waiting" );
                windowsLocked = true;
                BLOCKER.stop( );
            }
            return;
        }
        if( windowsLocked )
        {
            // Back from the lock screen Windows gives the keyboard to another window, and Java does
            // not notice it: a new bubble and new hooks, as if it was asked now
            log.info( "Windows was unlocked: asking for the password again" );
            newBubbleMade = false;
            askInNewBubble( );
            return;
        }
        final long now = System.currentTimeMillis( );
        if( chat.hasKeyboard( ) )
        {
            lastKeyboard = now;
            newBubbleMade = false;
        }
        else
        {
            chat.takeFocus( );
            if( now - lastKeyboard > NEW_BUBBLE_MILLIS && !newBubbleMade )
            {
                log.warning( "The password bubble does not get the keyboard: making a new one" );
                newBubbleMade = true;
                final long since = lastKeyboard;
                askInNewBubble( );
                lastKeyboard = since;
                return;
            }
        }
        if( now - lastKeyboard < GIVE_UP_MILLIS )
        {
            BLOCKER.beat( ); // the screen is alive: keep the lock
        }
    }

    private static void askInNewBubble( )
    {
        focusKeeper.stop( );
        BLOCKER.stop( );
        chat.dispose( );
        openChat( messenger );
        askPassword( );
    }

    /** Wrong password: the shimeji holds the mouse cursor for a while, then asks again. */
    private static void holdCursor( )
    {
        final int seconds = LockSettings.holdSeconds( );
        log.info( "Wrong password: catching the cursor and holding it for " + seconds + " s" );

        // Keyboard and mouse stop working at once; the shimeji runs to the cursor to grab it
        BLOCKER.start( InputBlocker.Mode.ALL, null );
        final Point cursor = java.awt.MouseInfo.getPointerInfo( ) != null ? java.awt.MouseInfo.getPointerInfo( ).getLocation( ) : null;
        boolean running = false;
        if( messenger != null && cursor != null )
        {
            messenger.setTalking( false );
            running = messenger.chaseMouse( );
        }
        chat.say( running ? "Senha errada! Peraí que eu vou pegar sua seta!" : "Senha errada! Peguei sua seta!" );

        final long chaseUntil = System.currentTimeMillis( ) + ( running ? 4000 : 0 );
        final long[ ] holdUntil = { 0 };
        holdTimer = new Timer( 100, null );
        holdTimer.addActionListener( e ->
        {
            final long now = System.currentTimeMillis( );
            if( WindowsSession.isLocked( ) )
            {
                windowsLocked = true;
                releaseCursor( ); // the lock screen of Windows needs keyboard and mouse
                return;
            }
            if( windowsLocked )
            {
                windowsLocked = false;
                BLOCKER.start( InputBlocker.Mode.ALL, null );
            }
            BLOCKER.beat( ); // the screen is alive: keep the lock
            if( holdUntil[ 0 ] == 0 )
            {
                // Running to the cursor: grab it when close enough (or after a few seconds)
                final Point hand = chat.handPoint( );
                if( cursor == null || hand.distance( cursor ) < 70 || now >= chaseUntil )
                {
                    if( messenger != null )
                    {
                        messenger.setTalking( true ); // stands still, holding the cursor
                    }
                    holdUntil[ 0 ] = now + seconds * 1000L;
                }
                return;
            }
            final long left = holdUntil[ 0 ] - now;
            if( left <= 0 )
            {
                holdTimer.stop( );
                BLOCKER.stop( );
                releaseCursor( );
                askPassword( );
                return;
            }
            // Keep the cursor in its hand (Windows lets it go when another window gets the focus)
            clipCursorTo( chat.handPoint( ) );
            chat.say( "Peguei sua seta e seu teclado!\nDevolvo em " + ( ( left + 999 ) / 1000 ) + " segundos." );
        } );
        holdTimer.start( );
    }

    /** Swallows keyboard and mouse input while the shimeji holds the cursor. */
    private static final InputBlocker BLOCKER = new InputBlocker( );

    private static void clipCursorTo( final Point point )
    {
        try
        {
            User32.INSTANCE.SetCursorPos( point.x, point.y );
            final RECT rect = new RECT( );
            rect.left = point.x;
            rect.top = point.y;
            rect.right = point.x + 1;
            rect.bottom = point.y + 1;
            User32.INSTANCE.ClipCursor( rect );
        }
        catch( final RuntimeException | LinkageError e )
        {
            log.log( Level.WARNING, "Could not hold the cursor", e );
        }
    }

    /** Gives the mouse cursor, the mouse buttons and the keyboard back. */
    private static void releaseCursor( )
    {
        try
        {
            if( isSupported( ) )
            {
                BLOCKER.stop( );
                User32.INSTANCE.ClipCursor( null );
            }
        }
        catch( final RuntimeException | LinkageError e )
        {
            // nothing more to do
        }
    }

    // ---------------------------------------------------------------- set-up conversation

    /** The right-click "set up" item: a conversation in the shimeji's speech bubble. */
    public static void setup( final Mascot mascot )
    {
        SwingUtilities.invokeLater( ( ) ->
        {
            if( busy || !isSupported( ) )
            {
                return;
            }
            busy = true;
            openChat( mascot );
            chat.setOnCancel( ( ) ->
            {
                chat.setOnCancel( null );
                chat.say( "Tudo bem, deixei como estava." );
                later( 1800, LockService::finish );
            } );
            askName( );
        } );
    }

    private static void askName( )
    {
        chat.ask( "Vamos configurar a trava! Qual é o seu nome?", false, LockSettings.name( ), name ->
        {
            if( name.isBlank( ) )
            {
                askName( );
            }
            else
            {
                askNewPassword( name.trim( ), "Prazer, " + name.trim( ) + "! Qual vai ser a senha?\n(no mínimo " + LockSettings.MIN_PASSWORD_LENGTH + " caracteres: números, letras ou os dois)" );
            }
        } );
    }

    private static void askNewPassword( final String name, final String question )
    {
        chat.ask( question, true, "", password ->
        {
            if( password.length( ) < LockSettings.MIN_PASSWORD_LENGTH )
            {
                askNewPassword( name, "Muito curta! Precisa ter no mínimo " + LockSettings.MIN_PASSWORD_LENGTH + " caracteres. Qual vai ser a senha?" );
                return;
            }
            chat.ask( "Repete a senha pra eu conferir.", true, "", repeated ->
            {
                if( !repeated.equals( password ) )
                {
                    askNewPassword( name, "As duas não bateram. Vamos de novo: qual vai ser a senha?" );
                }
                else
                {
                    askIdleMinutes( name, password, "Depois de quantos minutos com o computador parado eu peço a senha?" );
                }
            } );
        } );
    }

    private static void askIdleMinutes( final String name, final String password, final String question )
    {
        chat.ask( question, false, String.valueOf( LockSettings.idleMinutes( ) ), text ->
        {
            final Integer minutes = LockSettings.parse( text, 1, 1440 );
            if( minutes == null )
            {
                askIdleMinutes( name, password, "Me diz um número de minutos entre 1 e 1440." );
            }
            else
            {
                askHoldSeconds( name, password, minutes, "E se errarem a senha, por quantos segundos eu seguro a seta?" );
            }
        } );
    }

    private static void askHoldSeconds( final String name, final String password, final int minutes, final String question )
    {
        chat.ask( question, false, String.valueOf( LockSettings.holdSeconds( ) ), text ->
        {
            final Integer seconds = LockSettings.parse( text, 5, 600 );
            if( seconds == null )
            {
                askHoldSeconds( name, password, minutes, "Me diz um número de segundos entre 5 e 600." );
                return;
            }
            LockSettings.save( name, password, minutes, seconds );
            chat.setOnCancel( null );
            chat.say( "Pronto, " + name + "! Depois de " + minutes + " minutos parado, eu peço a senha. Quem errar fica " + seconds + " segundos sem a seta." );
            log.info( "Password lock set up" );
            later( 4000, LockService::finish );
        } );
    }

    // ---------------------------------------------------------------- shared

    /**
     * Shows the conversation as the speech bubble of a shimeji on the screen: it stops
     * where it is and talks. With no shimeji on the screen, a mascot peeks in from the edge.
     */
    private static void openChat( final Mascot preferred )
    {
        Mascot mascot = preferred;
        if( mascot == null || mascot.isAway( ) || mascot.getScreenBounds( ) == null )
        {
            mascot = Main.getInstance( ).getManager( ).findMessenger( );
        }
        if( mascot != null && mascot.getScreenBounds( ) != null )
        {
            final Mascot talking = mascot;
            talking.setTalking( true );
            messenger = talking;
            chat = new ChatWindow( ( ) -> talking.isAway( ) ? null : talking.getScreenBounds( ) );
        }
        else
        {
            chat = new ChatWindow( NotifyService.mascotImage( firstImageSet( ) ) );
        }
        chat.setOnCancel( null );
        chat.open( );
    }

    private static String firstImageSet( )
    {
        final java.util.List<String> sets = Main.getInstance( ).getImageSets( );
        return sets.isEmpty( ) ? "Shimeji" : sets.get( 0 );
    }

    private static void finish( )
    {
        focusKeeper.stop( );
        if( holdTimer != null )
        {
            holdTimer.stop( );
            holdTimer = null;
        }
        releaseCursor( ); // also gives keyboard and mouse back
        if( chat != null )
        {
            chat.dispose( );
            chat = null;
        }
        if( messenger != null )
        {
            messenger.setTalking( false ); // goes on with what it was doing
            messenger = null;
        }
        busy = false;
    }

    private static void later( final int millis, final Runnable action )
    {
        final Timer timer = new Timer( millis, e -> action.run( ) );
        timer.setRepeats( false );
        timer.start( );
    }
}
