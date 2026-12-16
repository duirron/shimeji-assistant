package com.group_finity.mascot.assistant;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser;

/**
 * This computer's keys, before Windows uses them, for {@link RemoteViewer}: by their position
 * on the keyboard, so that every layout, the accents and the Windows key work on the other
 * computer. Nothing is looked at unless the remote picture has the focus.
 */
final class RemoteKeyboard
{
    private static final Logger log = Logger.getLogger( RemoteKeyboard.class.getName( ) );

    private static final int EXTENDED = 0x01;
    private static final int INJECTED = 0x10;
    private static final int RELEASED = 0x80;

    /** The modifiers down at the moment. */
    record Held( boolean alt, boolean control, boolean shift, boolean windows )
    {
    }

    interface Listener
    {
        /** @return true if nothing on this computer should see the key */
        boolean key( String name, boolean down, Held held );
    }

    private final Listener listener;
    /** Pressed and given to the listener: their release also is. */
    private final Set<String> down = ConcurrentHashMap.newKeySet( );
    private final WinUser.LowLevelKeyboardProc procedure = this::onKey; // kept in a field: Windows calls it
    private volatile boolean listening;
    private volatile boolean stopped;
    private volatile int threadId;

    RemoteKeyboard( final Listener listener )
    {
        this.listener = listener;
    }

    void start( )
    {
        if( !Platform.isWindows( ) )
        {
            return;
        }
        final Thread thread = new Thread( this::run, "Shimeji remote viewer keyboard" );
        thread.setDaemon( true );
        thread.setPriority( Thread.MAX_PRIORITY );
        thread.start( );
    }

    void stop( )
    {
        listening = false;
        stopped = true;
        if( threadId != 0 )
        {
            User32.INSTANCE.PostThreadMessage( threadId, WinUser.WM_QUIT, new WPARAM( 0 ), new LPARAM( 0 ) );
        }
    }

    void listen( final boolean on )
    {
        listening = on;
    }

    void forget( )
    {
        down.clear( );
    }

    private LRESULT onKey( final int code, final WPARAM type, final WinUser.KBDLLHOOKSTRUCT info )
    {
        // Keys invented by programs stay here, or two computers seeing each other would never stop
        if( code >= 0 && listening && ( info.flags & INJECTED ) == 0 && take( info.scanCode, info.flags ) )
        {
            return new LRESULT( 1 );
        }
        return User32.INSTANCE.CallNextHookEx( null, code, type, new LPARAM( Pointer.nativeValue( info.getPointer( ) ) ) );
    }

    boolean take( final int scan, final int flags )
    {
        if( ( scan & 0x200 ) != 0 )
        {
            return true; // the Ctrl that Windows invents with AltGr: the other side invents its own
        }
        final String name = RemoteInput.nameOf( scan, ( flags & EXTENDED ) != 0 );
        if( name == null )
        {
            return false;
        }
        if( ( flags & RELEASED ) != 0 )
        {
            return down.remove( name ) && listener.key( name, false, held( ) );
        }
        final boolean taken = listener.key( name, true, held( ) );
        if( taken || name.startsWith( "Alt" ) )
        {
            down.add( name );
        }
        return taken;
    }

    private Held held( )
    {
        // AltGr writes characters: it is not a shortcut
        return new Held( down.contains( "AltLeft" ), either( "Control" ), either( "Shift" ), either( "Meta" ) );
    }

    private boolean either( final String key )
    {
        return down.contains( key + "Left" ) || down.contains( key + "Right" );
    }

    private void run( )
    {
        threadId = Kernel32.INSTANCE.GetCurrentThreadId( );
        final WinUser.HHOOK hook = User32.INSTANCE.SetWindowsHookEx( WinUser.WH_KEYBOARD_LL, procedure, Kernel32.INSTANCE.GetModuleHandle( null ), 0 );
        if( hook == null )
        {
            log.warning( "Could not listen to the keyboard for the remote screen" );
            return;
        }
        try
        {
            // Windows calls the procedure in this thread, through its messages
            final WinUser.MSG message = new WinUser.MSG( );
            while( !stopped && User32.INSTANCE.GetMessage( message, null, 0, 0 ) > 0 )
            {
                User32.INSTANCE.DispatchMessage( message );
            }
        }
        catch( final RuntimeException e )
        {
            log.log( Level.WARNING, "Keyboard of the remote screen stopped", e );
        }
        finally
        {
            User32.INSTANCE.UnhookWindowsHookEx( hook );
        }
    }
}
