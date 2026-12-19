package com.group_finity.mascot.win.jna;

import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.LongByReference;
import com.sun.jna.win32.StdCallLibrary;

/**
 * Wraps up Dwmapi to get access to the new Cloaked variable.
 * 
 * Visit kilkakon.com/shimeji for updates
 * @author Kilkakon
 */
public interface Dwmapi extends StdCallLibrary
{
    Dwmapi INSTANCE = Native.load( "Dwmapi", Dwmapi.class );
    
    int DWMWA_CLOAKED = 14;
    
    NativeLong DwmGetWindowAttribute( Pointer hwnd, int dwAttribute, LongByReference pvAttribute, int cbAttribute );

    /** The window as it is seen, without the invisible borders of Windows 10 and 11. */
    int DWMWA_EXTENDED_FRAME_BOUNDS = 9;

    NativeLong DwmGetWindowAttribute( Pointer hwnd, int dwAttribute, RECT pvAttribute, int cbAttribute );
}
