package com.group_finity.mascot.assistant;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagLayout;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

import com.sun.jna.Native;
import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;

/**
 * What whoever controls this computer from afar may ask for, as in RustDesk:
 * <ul>
 * <li>the screen black here ("privacy"): a black window over every monitor that Windows leaves
 * out of every picture of the screen, so the other side still sees the programs under it;</li>
 * <li>this mouse and keyboard blocked: only what comes from the other side (injected) passes.</li>
 * </ul>
 * Whoever is in front of this computer can always end both: Esc three times in two seconds.
 */
final class RemoteGuard
{
    private static final Logger log = Logger.getLogger( RemoteGuard.class.getName( ) );

    /** What jna-platform does not have. */
    interface Win extends StdCallLibrary
    {
        Win INSTANCE = Native.load( "user32", Win.class, W32APIOptions.DEFAULT_OPTIONS );

        /** Windows 10 2004 and later: WDA_EXCLUDEFROMCAPTURE. */
        boolean SetWindowDisplayAffinity( HWND window, int affinity );

        boolean SetLayeredWindowAttributes( HWND window, int key, byte alpha, int flags );
    }

    private static final int EXCLUDE_FROM_CAPTURE = 0x11;
    private static final int LAYERED = 0x00080000;
    private static final int TRANSPARENT = 0x00000020;
    private static final int TOOL_WINDOW = 0x00000080;
    private static final int NO_ACTIVATE = 0x08000000;
    private static final int ALPHA = 0x2;
    private static final int INJECTED_KEY = 0x10;
    private static final int INJECTED_MOUSE = 0x01;
    private static final int ESCAPE = 0x1B;
    private static final long ESCAPES_NANOS = TimeUnit.SECONDS.toNanos( 2 );

    /** Esc three times here: everything ends, and the other side is told. */
    private final Runnable freed;
    private final List<JWindow> curtains = new ArrayList<>( );
    private final WinUser.LowLevelKeyboardProc keys = this::onKey; // kept in fields: Windows calls them
    private final WinUser.LowLevelMouseProc mouse = this::onMouse;
    private final long[ ] escapes = new long[ 3 ];
    private int escapeCount;
    private volatile boolean blocking;
    private volatile boolean dark;
    private volatile int hookThread;

    RemoteGuard( final Runnable freed )
    {
        this.freed = freed;
    }

    boolean isDark( )
    {
        return dark;
    }

    boolean isBlocking( )
    {
        return blocking;
    }

    /**
     * @param who shown on the black screen, to whoever is here
     * @return null when done, or why not
     */
    synchronized String darken( final boolean on, final String who )
    {
        if( !Platform.isWindows( ) )
        {
            return "Isso só funciona no Windows.";
        }
        if( on == dark )
        {
            return null;
        }
        if( !on )
        {
            onEdt( this::removeCurtains );
            dark = false;
            hooks( );
            return null;
        }
        final String[ ] error = new String[ 1 ];
        onEdt( ( ) -> error[ 0 ] = putCurtains( who ) );
        if( error[ 0 ] != null )
        {
            return error[ 0 ];
        }
        dark = true;
        hooks( );
        return null;
    }

    /** @return null when done, or why not */
    synchronized String block( final boolean on )
    {
        if( !Platform.isWindows( ) )
        {
            return "Isso só funciona no Windows.";
        }
        blocking = on;
        hooks( );
        return null;
    }

    /** All back to normal. Any thread. */
    synchronized void end( )
    {
        blocking = false;
        if( dark )
        {
            dark = false;
            onEdt( this::removeCurtains );
        }
        hooks( );
    }

    // ---------------------------------------------------------------- the black screen

    private String putCurtains( final String who )
    {
        for( final GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment( ).getScreenDevices( ) )
        {
            final JWindow curtain = new JWindow( );
            curtain.setFocusableWindowState( false );
            curtain.setAlwaysOnTop( true );
            curtain.setType( Window.Type.UTILITY );
            final JPanel black = new JPanel( new GridBagLayout( ) );
            black.setBackground( Color.BLACK );
            final JLabel words = new JLabel( "<html><div style='text-align:center'>Este computador está sendo usado à distância por " + escape( who )
                                             + ".<br><br>Para liberar aqui, aperte Esc três vezes.</div></html>", SwingConstants.CENTER );
            words.setForeground( new Color( 0x8A8296 ) );
            words.setFont( words.getFont( ).deriveFont( Font.PLAIN, 18f ) );
            black.add( words );
            curtain.setContentPane( black );
            curtain.setBounds( device.getDefaultConfiguration( ).getBounds( ) );
            curtain.addNotify( ); // the window exists, not yet on the screen
            final HWND handle = new HWND( Native.getWindowPointer( curtain ) );
            // Left out of the pictures before it is ever shown; clicks and keys go through it
            if( !Win.INSTANCE.SetWindowDisplayAffinity( handle, EXCLUDE_FROM_CAPTURE ) )
            {
                curtain.dispose( );
                removeCurtains( );
                return "O Windows de lá é antigo demais para a tela preta (precisa do Windows 10 de 2020 ou mais novo).";
            }
            final int style = User32.INSTANCE.GetWindowLong( handle, WinUser.GWL_EXSTYLE );
            User32.INSTANCE.SetWindowLong( handle, WinUser.GWL_EXSTYLE, style | LAYERED | TRANSPARENT | TOOL_WINDOW | NO_ACTIVATE );
            Win.INSTANCE.SetLayeredWindowAttributes( handle, 0, (byte)255, ALPHA );
            curtain.setVisible( true );
            curtains.add( curtain );
        }
        return null;
    }

    private void removeCurtains( )
    {
        curtains.forEach( Window::dispose );
        curtains.clear( );
    }

    private static String escape( final String text )
    {
        return text.replace( "&", "&amp;" ).replace( "<", "&lt;" ).replace( ">", "&gt;" );
    }

    private static void onEdt( final Runnable task )
    {
        if( SwingUtilities.isEventDispatchThread( ) )
        {
            task.run( );
            return;
        }
        try
        {
            SwingUtilities.invokeAndWait( task );
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
        }
        catch( final java.lang.reflect.InvocationTargetException e )
        {
            log.log( Level.WARNING, "Remote guard", e.getCause( ) );
        }
    }

    // ---------------------------------------------------------------- this keyboard and mouse

    /** The hooks are there while either is on: the keyboard one also hears the three Esc. */
    private void hooks( )
    {
        final boolean wanted = blocking || dark;
        if( wanted && hookThread == 0 )
        {
            hookThread = -1;
            final Thread thread = new Thread( this::listen, "Shimeji remote guard" );
            thread.setDaemon( true );
            thread.setPriority( Thread.MAX_PRIORITY );
            thread.start( );
        }
        else if( !wanted && hookThread > 0 )
        {
            User32.INSTANCE.PostThreadMessage( hookThread, WinUser.WM_QUIT, new WPARAM( 0 ), new LPARAM( 0 ) );
            hookThread = 0;
        }
    }

    private void listen( )
    {
        final int me = Kernel32.INSTANCE.GetCurrentThreadId( );
        // The queue of this thread exists before anybody may post the end to it
        User32.INSTANCE.PeekMessage( new WinUser.MSG( ), null, 0, 0, 0 );
        synchronized( this )
        {
            if( !( blocking || dark ) )
            {
                hookThread = 0;
                return;
            }
            hookThread = me;
        }
        final WinUser.HMODULE module = Kernel32.INSTANCE.GetModuleHandle( null );
        final WinUser.HHOOK keyboard = User32.INSTANCE.SetWindowsHookEx( WinUser.WH_KEYBOARD_LL, keys, module, 0 );
        final WinUser.HHOOK pointer = User32.INSTANCE.SetWindowsHookEx( WinUser.WH_MOUSE_LL, mouse, module, 0 );
        try
        {
            final WinUser.MSG message = new WinUser.MSG( );
            while( User32.INSTANCE.GetMessage( message, null, 0, 0 ) > 0 )
            {
                User32.INSTANCE.DispatchMessage( message );
            }
        }
        catch( final RuntimeException e )
        {
            log.log( Level.WARNING, "The remote guard stopped", e );
        }
        finally
        {
            if( keyboard != null )
            {
                User32.INSTANCE.UnhookWindowsHookEx( keyboard );
            }
            if( pointer != null )
            {
                User32.INSTANCE.UnhookWindowsHookEx( pointer );
            }
            synchronized( this )
            {
                if( hookThread == me )
                {
                    hookThread = 0;
                }
            }
        }
    }

    private LRESULT onKey( final int code, final WPARAM type, final WinUser.KBDLLHOOKSTRUCT info )
    {
        if( code >= 0 && ( info.flags & INJECTED_KEY ) == 0 )
        {
            final boolean down = type.intValue( ) == WinUser.WM_KEYDOWN || type.intValue( ) == WinUser.WM_SYSKEYDOWN;
            if( down && info.vkCode == ESCAPE && ( blocking || dark ) && escaped( ) )
            {
                return new LRESULT( 1 );
            }
            if( blocking )
            {
                return new LRESULT( 1 ); // only what comes from the other side passes
            }
        }
        return User32.INSTANCE.CallNextHookEx( null, code, type, new LPARAM( Pointer.nativeValue( info.getPointer( ) ) ) );
    }

    private LRESULT onMouse( final int code, final WPARAM type, final WinUser.MSLLHOOKSTRUCT info )
    {
        if( code >= 0 && blocking && ( info.flags & INJECTED_MOUSE ) == 0 )
        {
            return new LRESULT( 1 );
        }
        return User32.INSTANCE.CallNextHookEx( null, code, type, new LPARAM( Pointer.nativeValue( info.getPointer( ) ) ) );
    }

    /** @return true on the third Esc in two seconds, which frees this computer */
    private boolean escaped( )
    {
        final long now = System.nanoTime( );
        escapes[ escapeCount++ % 3 ] = now;
        if( escapeCount < 3 || now - escapes[ escapeCount % 3 ] > ESCAPES_NANOS )
        {
            return false;
        }
        escapeCount = 0;
        // Not in the hook: Windows waits for it
        final Thread free = new Thread( ( ) ->
        {
            end( );
            freed.run( );
        }, "Shimeji remote guard freed" );
        free.setDaemon( true );
        free.start( );
        return true;
    }
}
