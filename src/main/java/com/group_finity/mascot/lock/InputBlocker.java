package com.group_finity.mascot.lock;

import java.util.logging.Level;
import java.util.logging.Logger;

import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HMODULE;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.platform.win32.WinUser.HHOOK;
import com.sun.jna.platform.win32.WinUser.KBDLLHOOKSTRUCT;
import com.sun.jna.platform.win32.WinUser.LowLevelKeyboardProc;
import com.sun.jna.platform.win32.WinUser.LowLevelMouseProc;
import com.sun.jna.platform.win32.WinUser.MSG;
import com.sun.jna.platform.win32.WinUser.MSLLHOOKSTRUCT;

/**
 * The shimeji's own screen lock: swallows keyboard and mouse input (Windows low-level
 * hooks).
 * <ul>
 * <li>{@link Mode#PASSWORD}: only typing in the shimeji's password bubble works. The
 * mouse does nothing, and system shortcuts (Windows key, Alt+Tab, Alt+F4, Alt+Esc,
 * Ctrl+Esc) are blocked.</li>
 * <li>{@link Mode#ALL}: nothing works (while it holds the cursor after a wrong password).</li>
 * </ul>
 * Ctrl+Alt+Del can never be blocked, and Windows drops a hook that stops answering, so
 * the user can never be locked out for good.
 */
final class InputBlocker
{
    enum Mode
    {
        NONE, PASSWORD, ALL
    }

    private static final Logger log = Logger.getLogger( InputBlocker.class.getName( ) );

    private static final int VK_TAB = 0x09;
    private static final int VK_ESCAPE = 0x1B;
    private static final int VK_F4 = 0x73;
    private static final int VK_LWIN = 0x5B;
    private static final int VK_RWIN = 0x5C;
    private static final int VK_CONTROL = 0x11;
    private static final int LLKHF_INJECTED = 0x10;
    private static final int LLKHF_ALTDOWN = 0x20;

    private volatile Mode mode = Mode.NONE;

    /**
     * Safety net: the lock only holds while the shimeji's screen is alive and calls
     * {@link #beat()}. If it stops answering, keyboard and mouse are given back.
     */
    private static final long HEARTBEAT_TIMEOUT_MILLIS = 5_000;
    private volatile long lastBeat;
    /** In PASSWORD mode, the only window typing may go to. */
    private volatile long allowedWindow;

    private Thread thread;
    private volatile int threadId;

    // Kept in fields so the garbage collector does not free the callbacks while hooked
    private final LowLevelKeyboardProc keyboard = this::onKey;
    private final LowLevelMouseProc mouse = this::onMouse;

    /** Starts (or switches to) a blocking mode. */
    synchronized void start( final Mode newMode, final Pointer passwordWindow )
    {
        beat( );
        allowedWindow = passwordWindow == null ? 0 : Pointer.nativeValue( passwordWindow );
        mode = newMode;
        if( thread == null && newMode != Mode.NONE )
        {
            thread = new Thread( this::run, "Shimeji input blocker" );
            thread.setDaemon( true );
            thread.start( );
        }
    }

    /** Gives keyboard and mouse back. */
    synchronized void stop( )
    {
        mode = Mode.NONE;
        if( thread == null )
        {
            return;
        }
        if( threadId != 0 )
        {
            User32.INSTANCE.PostThreadMessage( threadId, WinUser.WM_QUIT, new WPARAM( 0 ), new LPARAM( 0 ) );
        }
        threadId = 0;
        thread = null;
    }

    /** Called regularly by the shimeji's screen while the lock is on. */
    void beat( )
    {
        lastBeat = System.currentTimeMillis( );
    }

    /** The lock is on and the shimeji's screen is still answering. */
    private boolean locking( )
    {
        return mode != Mode.NONE && System.currentTimeMillis( ) - lastBeat < HEARTBEAT_TIMEOUT_MILLIS;
    }

    private LRESULT onKey( final int nCode, final WPARAM wParam, final KBDLLHOOKSTRUCT info )
    {
        if( nCode >= 0 && blocksKey( info ) )
        {
            return new LRESULT( 1 );
        }
        return User32.INSTANCE.CallNextHookEx( null, nCode, wParam, new LPARAM( Pointer.nativeValue( info.getPointer( ) ) ) );
    }

    private boolean blocksKey( final KBDLLHOOKSTRUCT info )
    {
        final Mode current = mode;
        if( !locking( ) )
        {
            return false;
        }
        if( current == Mode.ALL )
        {
            return true;
        }
        // PASSWORD: our own simulated keys (used to bring the bubble to the front) go through
        if( ( info.flags & LLKHF_INJECTED ) != 0 )
        {
            return false;
        }
        final int key = info.vkCode;
        final boolean alt = ( info.flags & LLKHF_ALTDOWN ) != 0;
        final boolean control = ( User32.INSTANCE.GetAsyncKeyState( VK_CONTROL ) & 0x8000 ) != 0;
        if( key == VK_LWIN || key == VK_RWIN || ( alt && ( key == VK_TAB || key == VK_ESCAPE || key == VK_F4 ) )
            || ( control && key == VK_ESCAPE ) )
        {
            return true; // system shortcuts: no leaving the password bubble
        }
        // Typing only goes to the password bubble
        final HWND foreground = User32.INSTANCE.GetForegroundWindow( );
        return foreground == null || Pointer.nativeValue( foreground.getPointer( ) ) != allowedWindow;
    }

    private LRESULT onMouse( final int nCode, final WPARAM wParam, final MSLLHOOKSTRUCT info )
    {
        if( nCode >= 0 && locking( ) )
        {
            return new LRESULT( 1 ); // the mouse does nothing while locked
        }
        return User32.INSTANCE.CallNextHookEx( null, nCode, wParam, new LPARAM( Pointer.nativeValue( info.getPointer( ) ) ) );
    }

    private void run( )
    {
        // Low-level hooks are called on the thread that set them, through its message loop
        final int mine = Kernel32.INSTANCE.GetCurrentThreadId( );
        final MSG message = new MSG( );
        User32.INSTANCE.PeekMessage( message, null, 0, 0, 0 ); // from here on it can be told to stop
        synchronized( this )
        {
            if( thread != Thread.currentThread( ) )
            {
                return; // stopped before it began
            }
            threadId = mine;
        }
        final HMODULE module = Kernel32.INSTANCE.GetModuleHandle( null );
        final HHOOK keyboardHook = User32.INSTANCE.SetWindowsHookEx( WinUser.WH_KEYBOARD_LL, keyboard, module, 0 );
        final HHOOK mouseHook = User32.INSTANCE.SetWindowsHookEx( WinUser.WH_MOUSE_LL, mouse, module, 0 );
        if( keyboardHook == null || mouseHook == null )
        {
            log.warning( "Could not block keyboard or mouse" );
        }
        try
        {
            while( User32.INSTANCE.GetMessage( message, null, 0, 0 ) > 0 )
            {
                User32.INSTANCE.TranslateMessage( message );
                User32.INSTANCE.DispatchMessage( message );
            }
        }
        catch( final RuntimeException e )
        {
            log.log( Level.WARNING, "Input blocker stopped", e );
        }
        finally
        {
            if( keyboardHook != null )
            {
                User32.INSTANCE.UnhookWindowsHookEx( keyboardHook );
            }
            if( mouseHook != null )
            {
                User32.INSTANCE.UnhookWindowsHookEx( mouseHook );
            }
            synchronized( this )
            {
                if( threadId == mine )
                {
                    threadId = 0; // a newer one may already be working
                }
            }
        }
    }
}
