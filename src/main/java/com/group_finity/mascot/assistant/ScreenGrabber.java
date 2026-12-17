package com.group_finity.mascot.assistant;

import java.util.ArrayList;
import java.util.List;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HBITMAP;
import com.sun.jna.platform.win32.WinDef.HDC;
import com.sun.jna.platform.win32.WinDef.RECT;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;

/**
 * Copies the picture of one monitor, quickly and many times: the same memory is used for
 * every picture. Works in real pixels, whatever the scale set in Windows.
 */
final class ScreenGrabber implements AutoCloseable
{
    /** A monitor, in the coordinates of the whole desktop. */
    record Monitor( int left, int top, int width, int height, boolean primary )
    {
    }

    /** What jna-platform does not have. */
    private interface Gdi extends StdCallLibrary
    {
        Gdi INSTANCE = Native.load( "gdi32", Gdi.class, W32APIOptions.DEFAULT_OPTIONS );

        boolean StretchBlt( HDC to, int x, int y, int width, int height, HDC from, int fromX, int fromY, int fromWidth, int fromHeight, int operation );

        int SetStretchBltMode( HDC dc, int mode );

        boolean GdiFlush( );
    }

    private static final int SRCCOPY = 0x00CC0020;
    private static final int HALFTONE = 4;
    /** Takes every other pixel instead of mixing them: rougher, but as fast as no scaling (19 ms against 33 here). */
    private static final int COLORONCOLOR = 3;

    private final Monitor monitor;
    private final boolean fast;
    private final int width;
    private final int height;
    private final HDC memory;
    private final HBITMAP bitmap;
    private final HANDLE previous;
    private final Pointer pixels;

    /** The monitors, the main one first, then from left to right. */
    static List<Monitor> monitors( )
    {
        final List<Monitor> list = new ArrayList<>( );
        User32.INSTANCE.EnumDisplayMonitors( null, null, ( handle, dc, rect, data ) ->
        {
            final WinUser.MONITORINFO info = new WinUser.MONITORINFO( );
            if( User32.INSTANCE.GetMonitorInfo( handle, info ).booleanValue( ) )
            {
                final RECT r = info.rcMonitor;
                list.add( new Monitor( r.left, r.top, r.right - r.left, r.bottom - r.top, ( info.dwFlags & WinUser.MONITORINFOF_PRIMARY ) != 0 ) );
            }
            return 1;
        }, new com.sun.jna.platform.win32.WinDef.LPARAM( 0 ) );
        list.sort( ( a, b ) -> a.primary( ) != b.primary( ) ? ( a.primary( ) ? -1 : 1 )
                                                            : a.left( ) != b.left( ) ? Integer.compare( a.left( ), b.left( ) )
                                                                                     : Integer.compare( a.top( ), b.top( ) ) );
        return list;
    }

    /** @param maxWidth wider monitors are made smaller, to this width */
    ScreenGrabber( final Monitor monitor, final int maxWidth )
    {
        this( monitor, maxWidth, false );
    }

    /**
     * @param maxWidth wider monitors are made smaller, to this width
     * @param fast when made smaller, quickly rather than smoothly
     */
    ScreenGrabber( final Monitor monitor, final int maxWidth, final boolean fast )
    {
        this.monitor = monitor;
        this.fast = fast;
        width = Math.min( monitor.width( ), maxWidth );
        height = (int)( (long)monitor.height( ) * width / monitor.width( ) );

        final HDC screen = User32.INSTANCE.GetDC( null );
        try
        {
            memory = GDI32.INSTANCE.CreateCompatibleDC( screen );
            final WinGDI.BITMAPINFO info = new WinGDI.BITMAPINFO( );
            info.bmiHeader.biWidth = width;
            info.bmiHeader.biHeight = -height; // top-down
            info.bmiHeader.biPlanes = 1;
            info.bmiHeader.biBitCount = 32;
            info.bmiHeader.biCompression = WinGDI.BI_RGB;
            final PointerByReference bits = new PointerByReference( );
            bitmap = GDI32.INSTANCE.CreateDIBSection( memory, info, WinGDI.DIB_RGB_COLORS, bits, null, 0 );
            if( bitmap == null )
            {
                GDI32.INSTANCE.DeleteDC( memory );
                throw new IllegalStateException( "CreateDIBSection failed" );
            }
            pixels = bits.getValue( );
            previous = GDI32.INSTANCE.SelectObject( memory, bitmap );
            Gdi.INSTANCE.SetStretchBltMode( memory, fast ? COLORONCOLOR : HALFTONE );
        }
        finally
        {
            User32.INSTANCE.ReleaseDC( null, screen );
        }
    }

    boolean fast( )
    {
        return fast;
    }

    Monitor monitor( )
    {
        return monitor;
    }

    int width( )
    {
        return width;
    }

    int height( )
    {
        return height;
    }

    /**
     * Copies the monitor now into pixels of 0xRRGGBB (width * height).
     *
     * @return false when Windows does not let it: the lock screen or a permission question is open
     */
    boolean grab( final int[ ] into )
    {
        final HDC screen = User32.INSTANCE.GetDC( null );
        if( screen == null )
        {
            return false;
        }
        try
        {
            final boolean copied = width == monitor.width( )
                    ? GDI32.INSTANCE.BitBlt( memory, 0, 0, width, height, screen, monitor.left( ), monitor.top( ), SRCCOPY )
                    : Gdi.INSTANCE.StretchBlt( memory, 0, 0, width, height, screen, monitor.left( ), monitor.top( ), monitor.width( ), monitor.height( ), SRCCOPY );
            if( !copied )
            {
                return false;
            }
            Gdi.INSTANCE.GdiFlush( );
            pixels.read( 0, into, 0, width * height );
            return true;
        }
        finally
        {
            User32.INSTANCE.ReleaseDC( null, screen );
        }
    }

    @Override
    public void close( )
    {
        GDI32.INSTANCE.SelectObject( memory, previous );
        GDI32.INSTANCE.DeleteObject( bitmap );
        GDI32.INSTANCE.DeleteDC( memory );
    }
}
