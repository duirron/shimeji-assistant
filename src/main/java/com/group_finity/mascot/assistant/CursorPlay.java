package com.group_finity.mascot.assistant;

import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.sun.jna.Platform;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinUser;

/**
 * The Aizen plays with the mouse arrow: when it is left still for a while, he runs to it, catches
 * it and throws it across the screen, and sometimes goes after it again. Touching the mouse ends
 * the game at once: the person always wins. Switched off in Configurações or by asking him.
 */
final class CursorPlay
{
    private static final Logger log = Logger.getLogger( CursorPlay.class.getName( ) );

    /** In the settings of the image set, as "Throwing" (the windows). */
    static final String SETTING = "BrincarSeta";

    private static final long STILL_MILLIS = 25_000;
    private static final long REST_MILLIS = 8 * 60_000;
    private static final long CHASE_MILLIS = 15_000;
    private static final int STEP_MILLIS = 15;

    private enum State { WAITING, CHASING, PLAYING }

    private static final ScheduledExecutorService CLOCK = Executors.newSingleThreadScheduledExecutor( task ->
    {
        final Thread thread = new Thread( task, "Shimeji cursor play" );
        thread.setDaemon( true );
        return thread;
    } );

    private static volatile State state = State.WAITING;
    private static long lastGame = System.currentTimeMillis( );
    private static long chaseStart;
    private static Point chasedAt;
    private static int rounds;
    /** Where this game put the arrow last: anywhere else means the person moved it. */
    private static Point placed;

    private CursorPlay( )
    {
    }

    static void start( )
    {
        if( Platform.isWindows( ) )
        {
            CLOCK.scheduleWithFixedDelay( CursorPlay::tick, 5, 500, TimeUnit.MILLISECONDS );
        }
    }

    static boolean isOn( final Mascot mascot )
    {
        return Main.getInstance( ).getMascotBooleanSetting( SETTING, mascot );
    }

    static void setOn( final Mascot mascot, final boolean on )
    {
        Main.getInstance( ).setMascotBooleanSetting( SETTING, mascot, on );
        if( !on )
        {
            state = State.WAITING;
        }
    }

    private static void tick( )
    {
        try
        {
            final Mascot mascot = Main.getInstance( ).getManager( ).findMessenger( );
            if( mascot == null || state == State.PLAYING )
            {
                return;
            }
            if( !isOn( mascot ) || busy( mascot ) )
            {
                state = State.WAITING;
                return;
            }
            final long now = System.currentTimeMillis( );
            final Point cursor = cursor( );
            if( state == State.WAITING )
            {
                if( now - lastGame < REST_MILLIS || idleMillis( ) < STILL_MILLIS || fullScreenInFront( )
                    || ThreadLocalRandom.current( ).nextDouble( ) > 0.05 )
                {
                    return;
                }
                rounds = 0;
                chase( mascot, cursor );
                return;
            }
            // Chasing: the person moved the mouse, he lets it be
            if( cursor.distance( chasedAt ) > 3 )
            {
                stop( );
                return;
            }
            final Point hand = hand( mascot );
            final boolean late = now - chaseStart > CHASE_MILLIS;
            if( hand.distance( cursor ) < 110 || late && Math.abs( hand.x - cursor.x ) < 300 )
            {
                state = State.PLAYING;
                CLOCK.execute( ( ) -> play( mascot ) );
            }
            else if( late )
            {
                stop( );
            }
        }
        catch( final RuntimeException e )
        {
            log.log( Level.FINE, "Cursor play", e );
            state = State.WAITING;
        }
    }

    /** Not while he talks, is held, is resting, or somebody uses this screen from afar. */
    private static boolean busy( final Mascot mascot )
    {
        return mascot.isTalking( ) || mascot.isDragging( ) || mascot.isPaused( ) || Companion.isQuiet( )
               || RemoteHost.isBeingSeen( ) || RemoteViewer.isAnyOpen( );
    }

    private static void chase( final Mascot mascot, final Point cursor )
    {
        if( mascot.chaseMouse( ) )
        {
            state = State.CHASING;
            chaseStart = System.currentTimeMillis( );
            chasedAt = cursor;
        }
    }

    private static void stop( )
    {
        state = State.WAITING;
        lastGame = System.currentTimeMillis( );
    }

    /** Catches the arrow, holds it a moment and throws it; sometimes goes after it again. */
    private static void play( final Mascot mascot )
    {
        try
        {
            placed = cursor( );
            // Caught: it goes to his hand and stays there
            if( !glide( placed, hand( mascot ), 220 ) )
            {
                return;
            }
            for( long end = System.currentTimeMillis( ) + 700; System.currentTimeMillis( ) < end; )
            {
                if( !moveTo( hand( mascot ) ) )
                {
                    return;
                }
                Thread.sleep( STEP_MILLIS );
            }
            if( !toss( mascot ) )
            {
                return;
            }
            mascot.gesture( "comemorar", false );
            if( ++rounds < 3 && ThreadLocalRandom.current( ).nextBoolean( ) )
            {
                Thread.sleep( 1500 );
                if( cursor( ).equals( placed ) && !busy( mascot ) )
                {
                    chase( mascot, placed ); // fetch!
                    return;
                }
            }
            stop( );
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
        }
        finally
        {
            if( state == State.PLAYING )
            {
                stop( );
            }
        }
    }

    /** Thrown the way he looks (or the other, near a side), in an arc, with two little bounces. */
    private static boolean toss( final Mascot mascot ) throws InterruptedException
    {
        final Point from = cursor( );
        final Rectangle area = monitorOf( from );
        final ThreadLocalRandom random = ThreadLocalRandom.current( );
        int direction = mascot.isLookRight( ) ? 1 : -1;
        if( direction > 0 ? area.x + area.width - from.x < 350 : from.x - area.x < 350 )
        {
            direction = -direction;
        }
        final int land = Math.max( area.x + 30, Math.min( area.x + area.width - 30, from.x + direction * random.nextInt( 350, 800 ) ) );
        final int ground = Math.max( area.y + 80, Math.min( area.y + area.height - 40, from.y + random.nextInt( -120, 160 ) ) );
        if( !arc( from, new Point( land, ground ), random.nextInt( 160, 320 ), 650 ) )
        {
            return false;
        }
        int x = land;
        for( final int height : new int[ ] { 60, 20 } )
        {
            final int next = Math.max( area.x + 10, Math.min( area.x + area.width - 10, x + direction * height ) );
            if( !arc( new Point( x, ground ), new Point( next, ground ), height, 120 + height * 3 ) )
            {
                return false;
            }
            x = next;
        }
        return true;
    }

    private static boolean arc( final Point from, final Point to, final int height, final int millis ) throws InterruptedException
    {
        final int steps = Math.max( 1, millis / STEP_MILLIS );
        for( int i = 1; i <= steps; i++ )
        {
            final double t = (double)i / steps;
            final int x = (int)Math.round( from.x + ( to.x - from.x ) * t );
            final int y = (int)Math.round( from.y + ( to.y - from.y ) * t - height * 4 * t * ( 1 - t ) );
            if( !moveTo( new Point( x, y ) ) )
            {
                return false;
            }
            Thread.sleep( STEP_MILLIS );
        }
        return true;
    }

    private static boolean glide( final Point from, final Point to, final int millis ) throws InterruptedException
    {
        return arc( from, to, 0, millis );
    }

    /** @return false when the person took the mouse back: the game ends there */
    private static boolean moveTo( final Point where )
    {
        if( cursor( ).distance( placed ) > 4 )
        {
            return false;
        }
        User32.INSTANCE.SetCursorPos( where.x, where.y );
        placed = where;
        return true;
    }

    /** Where he holds it: in front of him, at the height of his hands. */
    private static Point hand( final Mascot mascot )
    {
        final Rectangle body = mascot.getBounds( );
        return new Point( (int)body.getCenterX( ) + ( mascot.isLookRight( ) ? 22 : -22 ), body.y + body.height * 55 / 100 );
    }

    private static Point cursor( )
    {
        final WinDef.POINT point = new WinDef.POINT( );
        User32.INSTANCE.GetCursorPos( point );
        return new Point( point.x, point.y );
    }

    private static long idleMillis( )
    {
        final WinUser.LASTINPUTINFO info = new WinUser.LASTINPUTINFO( );
        User32.INSTANCE.GetLastInputInfo( info );
        return Integer.toUnsignedLong( com.sun.jna.platform.win32.Kernel32.INSTANCE.GetTickCount( ) - info.dwTime );
    }

    private static Rectangle monitorOf( final Point point )
    {
        for( final GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment( ).getScreenDevices( ) )
        {
            final Rectangle bounds = device.getDefaultConfiguration( ).getBounds( );
            if( bounds.contains( point ) )
            {
                return bounds;
            }
        }
        return GraphicsEnvironment.getLocalGraphicsEnvironment( ).getDefaultScreenDevice( ).getDefaultConfiguration( ).getBounds( );
    }

    /** A video or a game in full screen: not then. */
    private static boolean fullScreenInFront( )
    {
        final WinDef.HWND front = User32.INSTANCE.GetForegroundWindow( );
        if( front == null )
        {
            return false;
        }
        final char[ ] kind = new char[ 64 ];
        final String name = new String( kind, 0, User32.INSTANCE.GetClassName( front, kind, kind.length ) );
        if( name.equals( "Progman" ) || name.equals( "WorkerW" ) )
        {
            return false; // the desktop
        }
        final WinDef.RECT box = new WinDef.RECT( );
        User32.INSTANCE.GetWindowRect( front, box );
        final Rectangle window = box.toRectangle( );
        final Rectangle monitor = monitorOf( new Point( (int)window.getCenterX( ), (int)window.getCenterY( ) ) );
        return window.contains( monitor );
    }
}
