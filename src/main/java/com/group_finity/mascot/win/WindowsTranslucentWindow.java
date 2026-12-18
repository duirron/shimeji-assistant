package com.group_finity.mascot.win;

import java.awt.Graphics;
import java.awt.Component;
import java.awt.Rectangle;
import javax.swing.JWindow;

import com.group_finity.mascot.image.NativeImage;
import com.group_finity.mascot.image.TranslucentWindow;
import com.group_finity.mascot.win.jna.BLENDFUNCTION;
import com.group_finity.mascot.win.jna.Gdi32;
import com.group_finity.mascot.win.jna.POINT;
import com.group_finity.mascot.win.jna.RECT;
import com.group_finity.mascot.win.jna.SIZE;
import com.group_finity.mascot.win.jna.User32;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

/**
 * The image window with alpha.
 * {@link #setImage(WindowsNativeImage)} set in {@link WindowsNativeImage} can be displayed on the desktop.
 * 
 * {@link #setAlpha(int)} may be specified when the concentration of view.
 *
 * Original Author: Yuki Yamada of Group Finity (http://www.group-finity.com/Shimeji/)
 * Currently developed by Shimeji-ee Group.
 */
class WindowsTranslucentWindow extends JWindow implements TranslucentWindow
{
    private static final long serialVersionUID = 1L;
	
    @Override
    public Component asComponent( )
    {
        return this;
    }

    /**
     * Draw a picture with a value of alpha.
     * @param imageHandle bitmap handle.
     * @param alpha concentrations shown. 0 = not at all, 255 = full display.
     */
    private void paint( final Pointer imageHandle, final int alpha )
    {
        paint( imageHandle, alpha, null );
    }

    /**
     * Draws the image; with a destination it also moves the window there in the same
     * call, so position and picture change together (no frame of the new picture at
     * the old place, or the other way round).
     */
    private void paint( final Pointer imageHandle, final int alpha, final Rectangle destination )
    {
        // A bitmap can be selected into one DC at a time: the Swing thread (repaints) and
        // the animation thread (showAt) must not draw at once
        synchronized( paintLock )
        {
            if( destination != null )
            {
                // the part of the picture that is shown, when it is cut at a wall
                source = new java.awt.Point( destination.x - wholeX, destination.y - wholeY );
            }
            paintLocked( imageHandle, alpha, destination );
        }
    }

    /** Where the whole picture would be (the window may show only part of it) and the part shown. */
    private int wholeX;
    private int wholeY;
    private java.awt.Point source = new java.awt.Point( );
    private volatile Rectangle clip;

    @Override
    public void setClip( final Rectangle area )
    {
        clip = area;
    }

    /** The part of the picture at these bounds that may be seen. */
    private Rectangle visible( final Rectangle bounds )
    {
        final Rectangle area = clip;
        if( area == null )
        {
            return bounds;
        }
        final Rectangle seen = bounds.intersection( area );
        return seen.isEmpty( ) ? bounds : seen;
    }

    @Override
    public void moveTo( final Rectangle bounds )
    {
        if( clip == null )
        {
            setLocation( bounds.x, bounds.y );
        }
        else
        {
            showAt( bounds );
        }
    }

    private void paintLocked( final Pointer imageHandle, final int alpha, final Rectangle destination )
    {
        final Pointer hWnd = Native.getComponentPointer( this );

        if( hWnd != null && User32.INSTANCE.IsWindow(hWnd) != 0 )
        {
            final int exStyle = User32.INSTANCE.GetWindowLongW( hWnd, User32.GWL_EXSTYLE );
            if( ( exStyle & User32.WS_EX_LAYERED ) == 0 )
            {
                User32.INSTANCE.SetWindowLongW( hWnd, User32.GWL_EXSTYLE, exStyle | User32.WS_EX_LAYERED );
            }

            // Create a DC source of the image
            final Pointer clientDC = User32.INSTANCE.GetDC( hWnd );
            final Pointer memDC = Gdi32.INSTANCE.CreateCompatibleDC( clientDC );
            final Pointer oldBmp = Gdi32.INSTANCE.SelectObject( memDC, imageHandle );

            User32.INSTANCE.ReleaseDC( hWnd, clientDC );

            // Destination Area
            final RECT windowRect = new RECT( );
            User32.INSTANCE.GetWindowRect( hWnd, windowRect );

            // Forward
            final BLENDFUNCTION bf = new BLENDFUNCTION( );
            bf.BlendOp = BLENDFUNCTION.AC_SRC_OVER;
            bf.BlendFlags = 0;
            bf.SourceConstantAlpha = (byte)alpha; // Level set
            bf.AlphaFormat = BLENDFUNCTION.AC_SRC_ALPHA;

            final POINT lt = new POINT( );
            final SIZE size = new SIZE( );
            if( destination != null )
            {
                lt.x = destination.x;
                lt.y = destination.y;
                size.cx = destination.width;
                size.cy = destination.height;
            }
            else
            {
                lt.x = windowRect.left;
                lt.y = windowRect.top;
                size.cx = windowRect.Width( );
                size.cy = windowRect.Height( );
            }
            final POINT from = new POINT( );
            from.x = source.x;
            from.y = source.y;
            User32.INSTANCE.UpdateLayeredWindow( 
                            hWnd, Pointer.NULL, 
                            lt, size,
                            memDC, from, 0, bf, User32.ULW_ALPHA );

            // Replace the bitmap you
            Gdi32.INSTANCE.SelectObject( memDC, oldBmp );
            Gdi32.INSTANCE.DeleteDC( memDC );

            // Bring to front
            //if( alwaysOnTop )
            //{
            //    User32.INSTANCE.BringWindowToTop( hWnd );
            //}
        }
    }

    /**
     * Image to display.
     */
    private WindowsNativeImage image;

    /**
     * The concentration shown. 0 = not at all, 255 = full display.
     */
    private int alpha = 255;

    @Override
    public String toString( )
    {
        return "LayeredWindow[hashCode=" + hashCode() + ",bounds=" + getBounds( ) + "]";
    }

    @Override
    public void setVisible( final boolean visible )
    {
        shownBounds = null; // shown again: drawn again
        super.setVisible( visible );
    }

    @Override
    public void paint( final Graphics g )
    {
        if( getImage() != null )
        {
            // JNI with drawing images using the a value.
            paint( getImage( ).getHandle( ), getAlpha( ) );
        }
    }

    private WindowsNativeImage getImage( )
    {
        return image;
    }

    @Override
    public void setImage( final NativeImage image )
    {
        this.image = (WindowsNativeImage)image;
    }

    public int getAlpha( )
    {
        return alpha;
    }

    public void setAlpha( final int alpha )
    {
        this.alpha = alpha;
    }

    @Override
    public void updateImage( )
    {
        repaint( );
    }

    /** What was drawn last by showAt: the same picture at the same place is not drawn again. */
    private Pointer shownHandle;
    private int shownAlpha;
    private Rectangle shownBounds;

    @Override
    public void showAt( final Rectangle bounds )
    {
        final WindowsNativeImage current = getImage( );
        if( current != null && isDisplayable( ) )
        {
            // Standing still: 25 times a second the same picture in the same place cost 2-3% of a core
            final Rectangle seen = visible( bounds );
            if( isVisible( ) && current.getHandle( ).equals( shownHandle ) && getAlpha( ) == shownAlpha && bounds.equals( shownBounds )
                && seen.equals( getBounds( ) ) )
            {
                return;
            }
            shownHandle = current.getHandle( );
            shownAlpha = getAlpha( );
            shownBounds = new Rectangle( bounds );
            synchronized( paintLock )
            {
                wholeX = bounds.x;
                wholeY = bounds.y;
            }
            // Move and redraw in one native call...
            paint( current.getHandle( ), getAlpha( ), seen );
            // ...then tell Swing where the window now is (it is already there: nothing moves)
            setBounds( seen );
        }
        else
        {
            synchronized( paintLock )
            {
                wholeX = bounds.x;
                wholeY = bounds.y;
                source = new java.awt.Point( );
            }
            setBounds( bounds );
            repaint( );
        }
    }

    private final transient Object paintLock = new Object( );
    
    @Override
    public void bringToFront( )
    {
        super.toFront( );
    }

    @Override
    public void keepOnTop( )
    {
        final Pointer hWnd = isDisplayable( ) ? Native.getComponentPointer( this ) : null;
        if( hWnd != null && isVisible( ) )
        {
            // Asynchronous: never waits for the Swing thread
            User32.INSTANCE.SetWindowPos( hWnd, User32.HWND_TOPMOST, 0, 0, 0, 0,
                    User32.SWP_NOMOVE | User32.SWP_NOSIZE | User32.SWP_NOACTIVATE
                    | User32.SWP_NOOWNERZORDER | User32.SWP_ASYNCWINDOWPOS );
        }
    }
}