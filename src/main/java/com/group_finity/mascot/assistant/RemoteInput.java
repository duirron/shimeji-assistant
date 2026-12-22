package com.group_finity.mascot.assistant;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.DWORD;
import com.sun.jna.platform.win32.WinDef.LONG;
import com.sun.jna.platform.win32.WinDef.POINT;
import com.sun.jna.platform.win32.WinDef.WORD;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;

/**
 * The mouse and the keyboard of whoever is controlling this computer from another one.
 * Keys are sent by their position on the keyboard (scan code), like a real keyboard, so
 * accents and shortcuts work as they do here. Everything held down is let go of by
 * {@link #releaseAll()}, which runs whenever the connection stops.
 */
final class RemoteInput
{
    /** What jna-platform does not have. */
    interface Win extends StdCallLibrary
    {
        Win INSTANCE = Native.load( "user32", Win.class, W32APIOptions.DEFAULT_OPTIONS );

        boolean GetCursorInfo( CursorInfo info );

        Pointer LoadCursor( Pointer instance, Pointer name );

        boolean LockWorkStation( );

        int GetClipboardSequenceNumber( );

        void SwitchToThisWindow( Pointer window, boolean altTab );
    }

    /** What jna-platform does not have, with plain pointers. */
    interface Process extends StdCallLibrary
    {
        Process KERNEL = Native.load( "kernel32", Process.class, W32APIOptions.DEFAULT_OPTIONS );
        Process ADVAPI = Native.load( "advapi32", Process.class, W32APIOptions.DEFAULT_OPTIONS );

        Pointer OpenProcess( int access, boolean inherit, int pid );

        boolean CloseHandle( Pointer handle );

        Pointer GetCurrentProcess( );

        boolean OpenProcessToken( Pointer process, int access, com.sun.jna.ptr.PointerByReference token );

        boolean GetTokenInformation( Pointer token, int what, Pointer into, int size, com.sun.jna.ptr.IntByReference needed );
    }

    private static final int QUERY_LIMITED = 0x1000;
    private static final int TOKEN_QUERY = 0x0008;
    private static final int TOKEN_ELEVATION = 20;

    /** Whether the process is run as administrator. Not even allowed to look: it is above this one too. */
    private static boolean isAdmin( final Pointer process )
    {
        final com.sun.jna.ptr.PointerByReference token = new com.sun.jna.ptr.PointerByReference( );
        if( !Process.ADVAPI.OpenProcessToken( process, TOKEN_QUERY, token ) )
        {
            return true;
        }
        try
        {
            final com.sun.jna.Memory answer = new com.sun.jna.Memory( 4 );
            final boolean known = Process.ADVAPI.GetTokenInformation( token.getValue( ), TOKEN_ELEVATION, answer, 4, new com.sun.jna.ptr.IntByReference( ) );
            return !known || answer.getInt( 0 ) != 0;
        }
        finally
        {
            Process.KERNEL.CloseHandle( token.getValue( ) );
        }
    }

    private static final boolean SELF_ADMIN = isAdmin( Process.KERNEL.GetCurrentProcess( ) );

    /**
     * A window run as administrator in front takes no mouse or keyboard from a normal program, and
     * Windows throws away all that is sent while it is there. The focus goes to the taskbar instead.
     * When Windows does not let this program choose the window in front (it was put there by another
     * one), the taskbar shows the desktop and then the windows again, as Windows+D twice: the window
     * stays open and where it was, only no longer in front.
     *
     * @return the title of the window that was in front, or null if there was none such
     */
    static String leaveAdminWindow( )
    {
        if( SELF_ADMIN )
        {
            return null;
        }
        final com.sun.jna.platform.win32.WinDef.HWND front = User32.INSTANCE.GetForegroundWindow( );
        if( front == null )
        {
            return null;
        }
        final com.sun.jna.ptr.IntByReference pid = new com.sun.jna.ptr.IntByReference( );
        User32.INSTANCE.GetWindowThreadProcessId( front, pid );
        if( pid.getValue( ) == 0 || pid.getValue( ) == ProcessHandle.current( ).pid( ) )
        {
            return null;
        }
        final Pointer process = Process.KERNEL.OpenProcess( QUERY_LIMITED, false, pid.getValue( ) );
        if( process == null )
        {
            return null; // gone, or a part of Windows itself
        }
        try
        {
            if( !isAdmin( process ) )
            {
                return null;
            }
        }
        finally
        {
            Process.KERNEL.CloseHandle( process );
        }
        final char[ ] text = new char[ 200 ];
        final int length = User32.INSTANCE.GetWindowText( front, text, text.length );
        final com.sun.jna.platform.win32.WinDef.HWND bar = User32.INSTANCE.FindWindow( "Shell_TrayWnd", null );
        if( bar == null )
        {
            return null;
        }
        User32.INSTANCE.SetForegroundWindow( bar );
        if( front.equals( User32.INSTANCE.GetForegroundWindow( ) ) )
        {
            showDesktop( bar );
            if( !front.equals( User32.INSTANCE.GetForegroundWindow( ) ) )
            {
                showDesktop( bar ); // the windows back
                if( front.equals( User32.INSTANCE.GetForegroundWindow( ) ) )
                {
                    showDesktop( bar ); // it came back in front: the desktop stays
                }
            }
        }
        return new String( text, 0, Math.max( 0, length ) );
    }

    @Structure.FieldOrder( { "cbSize", "flags", "hCursor", "ptScreenPos" } )
    public static class CursorInfo extends Structure
    {
        public int cbSize;
        public int flags;
        public Pointer hCursor;
        public POINT ptScreenPos;
    }

    private static final int KEY_EXTENDED = 1;
    private static final int KEY_UP = 2;
    private static final int KEY_UNICODE = 4;
    private static final int KEY_SCANCODE = 8;

    private static final int MOVE = 0x0001;
    private static final int WHEEL = 0x0800;
    private static final int HORIZONTAL_WHEEL = 0x1000;
    private static final int WHOLE_DESKTOP = 0x4000;
    private static final int ABSOLUTE = 0x8000;
    /** left, middle, right: down and up. */
    private static final int[ ][ ] BUTTONS = { { 0x0002, 0x0004 }, { 0x0020, 0x0040 }, { 0x0008, 0x0010 } };

    /** Key names of the browsers (KeyboardEvent.code) -> scan code; 0xE000 = extended key. */
    private static final Map<String, Integer> KEYS = new HashMap<>( );
    static
    {
        final String[ ] rows = {
                "Escape Digit1 Digit2 Digit3 Digit4 Digit5 Digit6 Digit7 Digit8 Digit9 Digit0 Minus Equal Backspace Tab "
                + "KeyQ KeyW KeyE KeyR KeyT KeyY KeyU KeyI KeyO KeyP BracketLeft BracketRight Enter ControlLeft "
                + "KeyA KeyS KeyD KeyF KeyG KeyH KeyJ KeyK KeyL Semicolon Quote Backquote ShiftLeft Backslash "
                + "KeyZ KeyX KeyC KeyV KeyB KeyN KeyM Comma Period Slash ShiftRight NumpadMultiply AltLeft Space CapsLock "
                + "F1 F2 F3 F4 F5 F6 F7 F8 F9 F10 - ScrollLock Numpad7 Numpad8 Numpad9 NumpadSubtract "
                + "Numpad4 Numpad5 Numpad6 NumpadAdd Numpad1 Numpad2 Numpad3 Numpad0 NumpadDecimal - - IntlBackslash F11 F12" };
        int scan = 1;
        for( final String name : rows[ 0 ].split( " " ) )
        {
            KEYS.put( name, scan++ );
        }
        KEYS.remove( "-" );
        KEYS.putAll( Map.of( "IntlRo", 0x73, "IntlYen", 0x7D, "NumpadComma", 0x7E ) ); // ABNT2: / and the keypad's point
        KEYS.putAll( Map.of( "NumpadEnter", 0xE01C, "ControlRight", 0xE01D, "NumpadDivide", 0xE035, "PrintScreen", 0xE037,
                             "AltRight", 0xE038, "NumLock", 0xE045, "Home", 0xE047, "ArrowUp", 0xE048, "PageUp", 0xE049 ) );
        KEYS.putAll( Map.of( "ArrowLeft", 0xE04B, "ArrowRight", 0xE04D, "End", 0xE04F, "ArrowDown", 0xE050, "PageDown", 0xE051,
                             "Insert", 0xE052, "Delete", 0xE053, "MetaLeft", 0xE05B, "MetaRight", 0xE05C, "ContextMenu", 0xE05D ) );
    }

    /** Windows cursors -> the same ones in the browser. */
    private static final Map<Pointer, String> CURSORS = new HashMap<>( );
    static
    {
        final Object[ ][ ] known = { { 32512, "default" }, { 32513, "text" }, { 32514, "wait" }, { 32515, "crosshair" }, { 32642, "nwse-resize" },
                { 32643, "nesw-resize" }, { 32644, "ew-resize" }, { 32645, "ns-resize" }, { 32646, "move" }, { 32648, "not-allowed" },
                { 32649, "pointer" }, { 32650, "progress" } };
        for( final Object[ ] cursor : known )
        {
            CURSORS.put( Win.INSTANCE.LoadCursor( null, new Pointer( (Integer)cursor[ 0 ] ) ), (String)cursor[ 1 ] );
        }
    }

    private final Set<String> keysDown = new LinkedHashSet<>( );
    private final Set<Integer> buttonsDown = new HashSet<>( );

    /** The name of a key pressed here, from its scan code, or null if it is not one that goes. */
    static String nameOf( final int scan, final boolean extended )
    {
        if( scan == 0x36 )
        {
            return "ShiftRight"; // Windows says it is an extended key, but it is not
        }
        final int wanted = extended ? 0xE000 | scan : scan;
        for( final Map.Entry<String, Integer> key : KEYS.entrySet( ) )
        {
            if( key.getValue( ) == wanted )
            {
                return key.getKey( );
            }
        }
        return null;
    }

    static boolean knows( final String key )
    {
        return KEYS.containsKey( key );
    }

    /** @param fx place in the monitor, from 0 (left) to 1 (right); fy the same, from the top */
    synchronized void move( final ScreenGrabber.Monitor monitor, final double fx, final double fy )
    {
        final int x = monitor.left( ) + (int)Math.round( clamp( fx ) * ( monitor.width( ) - 1 ) );
        final int y = monitor.top( ) + (int)Math.round( clamp( fy ) * ( monitor.height( ) - 1 ) );
        final int left = User32.INSTANCE.GetSystemMetrics( 76 );
        final int top = User32.INSTANCE.GetSystemMetrics( 77 );
        final int width = User32.INSTANCE.GetSystemMetrics( 78 );
        final int height = User32.INSTANCE.GetSystemMetrics( 79 );
        mouse( MOVE | ABSOLUTE | WHOLE_DESKTOP, (int)Math.round( ( x - left ) * 65535.0 / ( width - 1 ) ),
               (int)Math.round( ( y - top ) * 65535.0 / ( height - 1 ) ), 0 );
    }

    /** @param button 0 left, 1 middle, 2 right */
    synchronized void button( final int button, final boolean down )
    {
        if( button < 0 || button > 2 || ( down ? !buttonsDown.add( button ) : !buttonsDown.remove( button ) ) )
        {
            return;
        }
        mouse( BUTTONS[ button ][ down ? 0 : 1 ], 0, 0, 0 );
    }

    synchronized void wheel( final int x, final int y )
    {
        if( y != 0 )
        {
            mouse( WHEEL, 0, 0, Math.max( -2400, Math.min( 2400, y ) ) );
        }
        if( x != 0 )
        {
            mouse( HORIZONTAL_WHEEL, 0, 0, Math.max( -2400, Math.min( 2400, x ) ) );
        }
    }

    /** A key going down (again and again while it is held, like a keyboard does) or up. */
    synchronized void key( final String name, final boolean down )
    {
        final Integer scan = KEYS.get( name );
        if( scan == null || ( !down && !keysDown.contains( name ) ) )
        {
            return;
        }
        if( down )
        {
            keysDown.add( name );
        }
        else
        {
            keysDown.remove( name );
        }
        keyboard( 0, scan & 0xFF, KEY_SCANCODE | ( scan > 0xFF ? KEY_EXTENDED : 0 ) | ( down ? 0 : KEY_UP ) );
    }

    /** Keys pressed together, such as Alt + Tab. */
    synchronized void combination( final List<String> names )
    {
        for( final String name : names )
        {
            key( name, true );
        }
        for( int i = names.size( ) - 1; i >= 0; i-- )
        {
            key( names.get( i ), false );
        }
    }

    /** Types text, whatever the keyboard layout. */
    synchronized void type( final String text )
    {
        for( final char c : text.replace( "\r\n", "\n" ).toCharArray( ) )
        {
            if( c == '\n' )
            {
                combination( List.of( "Enter" ) );
                continue;
            }
            keyboard( 0, c, KEY_UNICODE );
            keyboard( 0, c, KEY_UNICODE | KEY_UP );
        }
    }

    synchronized void releaseAll( )
    {
        for( final String name : List.copyOf( keysDown ) )
        {
            key( name, false );
        }
        for( final int button : List.copyOf( buttonsDown ) )
        {
            button( button, false );
        }
    }

    /** What the taskbar does with Windows+D. */
    private static void showDesktop( final com.sun.jna.platform.win32.WinDef.HWND bar )
    {
        User32.INSTANCE.PostMessage( bar, 0x0111, new com.sun.jna.platform.win32.WinDef.WPARAM( 407 ), new com.sun.jna.platform.win32.WinDef.LPARAM( 0 ) );
        try
        {
            Thread.sleep( 600 );
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
        }
    }

    /** The cursor shown now, as a CSS name. */
    /** The mouse here: its shape as a CSS cursor name, where it is on the whole desktop and whether it is drawn (games hide it). */
    record Shown( String shape, int x, int y, boolean visible )
    {
    }

    static Shown cursor( )
    {
        final CursorInfo info = new CursorInfo( );
        info.cbSize = info.size( );
        if( !Win.INSTANCE.GetCursorInfo( info ) )
        {
            return new Shown( "default", 0, 0, false );
        }
        final String shape = info.flags != 1 ? "default" : CURSORS.getOrDefault( info.hCursor, "default" );
        return new Shown( shape, info.ptScreenPos.x, info.ptScreenPos.y, info.flags == 1 );
    }

    private static double clamp( final double value )
    {
        return Double.isNaN( value ) ? 0 : Math.max( 0, Math.min( 1, value ) );
    }

    private static void mouse( final int flags, final int x, final int y, final int data )
    {
        final WinUser.INPUT input = new WinUser.INPUT( );
        input.type = new DWORD( WinUser.INPUT.INPUT_MOUSE );
        input.input.setType( "mi" );
        input.input.mi.dx = new LONG( x );
        input.input.mi.dy = new LONG( y );
        input.input.mi.mouseData = new DWORD( data & 0xFFFFFFFFL );
        input.input.mi.dwFlags = new DWORD( flags );
        User32.INSTANCE.SendInput( new DWORD( 1 ), new WinUser.INPUT[ ] { input }, input.size( ) );
    }

    private static void keyboard( final int virtualKey, final int scan, final int flags )
    {
        final WinUser.INPUT input = new WinUser.INPUT( );
        input.type = new DWORD( WinUser.INPUT.INPUT_KEYBOARD );
        input.input.setType( "ki" );
        input.input.ki.wVk = new WORD( virtualKey );
        input.input.ki.wScan = new WORD( scan );
        input.input.ki.dwFlags = new DWORD( flags );
        User32.INSTANCE.SendInput( new DWORD( 1 ), new WinUser.INPUT[ ] { input }, input.size( ) );
    }
}
