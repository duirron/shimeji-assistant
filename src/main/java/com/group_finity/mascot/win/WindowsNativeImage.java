package com.group_finity.mascot.win;

import java.awt.image.BufferedImage;
import com.group_finity.mascot.Main;
import com.group_finity.mascot.exception.OutOfMemoryException;
import com.group_finity.mascot.image.NativeImage;
import com.group_finity.mascot.win.jna.BITMAP;
import com.group_finity.mascot.win.jna.BITMAPINFOHEADER;
import com.group_finity.mascot.win.jna.Gdi32;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

/**
 * (@link WindowsTranslucentWindow) a value that can be used with images.
 * 
 * {@link WindowsTranslucentWindow} is available because only Windows bitmap
 * {@link BufferedImage} existing copy pixels from a Windows bitmap.
 * 
 * Original Author: Yuki Yamada of Group Finity (http://www.group-finity.com/Shimeji/)
 * Currently developed by Shimeji-ee Group.
 */
class WindowsNativeImage implements NativeImage
{
    /**
     * Windows Bitmap handler.
     */
    private final Pointer nativeHandle;

    public WindowsNativeImage( final BufferedImage image, final boolean mirror ) throws OutOfMemoryException
    {
        nativeHandle = createNative( image.getWidth( ), image.getHeight( ) );

        int[ ] rbgValues = image.getRGB( 0, 0, image.getWidth( ), image.getHeight( ), null, 0, image.getWidth( ) );

        flushNative( nativeHandle, rbgValues, mirror );
    }

    @Override
    public void dispose( )
    {
        freeNative( nativeHandle );
    }
    
    /**
    * Windows to create a bitmap.
    * @ Param width width of the bitmap.
    * @ Param height the height of the bitmap.
    * @ Return the handle of a bitmap that you create.
     */
    private static Pointer createNative( final int width, final int height ) throws OutOfMemoryException
    {
        final BITMAPINFOHEADER bmi = new BITMAPINFOHEADER( );
        bmi.biSize = 40;
        bmi.biWidth = width;
        bmi.biHeight = height;
        bmi.biPlanes = 1;
        bmi.biBitCount = 32;

        final Pointer hBitmap = Gdi32.INSTANCE.CreateDIBSection( Pointer.NULL, bmi, Gdi32.DIB_RGB_COLORS, Pointer.NULL, Pointer.NULL, 0 );

        if( hBitmap == Pointer.NULL )
            throw new OutOfMemoryException( );
        
        return hBitmap;
    }

    /**
     * {@link BufferedImage} to reflect the contents of the bitmap.
     * @param nativeHandle bitmap handle.
     * @param rgb ARGB of the picture.
     */
    private static void flushNative( final Pointer nativeHandle, final int[ ] rgb, final boolean mirror )
    {
        final BITMAP bmp = new BITMAP( );
        Gdi32.INSTANCE.GetObjectW( nativeHandle, Main.getInstance( ).getPlatform( ).getBitmapSize( ) + Native.POINTER_SIZE, bmp );

        // Copy at the pixel level. These dimensions are already scaled
        int width = bmp.bmWidth;
        int height = bmp.bmHeight;
        final int destPitch = ( ( bmp.bmWidth * bmp.bmBitsPixel ) + 31 ) / 32 * 4;
        int destIndex = destPitch * ( height - 1 );
        int srcColIndex = mirror ? width - 1 : 0;

        for( int y = 0; y < height; ++y )
        {
            for( int x = 0; x < width; ++x )
            {
                bmp.bmBits.setInt( destIndex + x * 4L, ( rgb[ srcColIndex ] & 0xFF000000 ) == 0 ? 0 : rgb[ srcColIndex ] );
                srcColIndex += mirror ? -1 : 1;
            }
            
            destIndex -= destPitch;
            if( mirror )
                srcColIndex += width * 2;
        }
    }

    /**
    * Windows to open a bitmap.
    * @ Param nativeHandle bitmap handle.
     */
    private static void freeNative( final Pointer nativeHandle )
    {
        Gdi32.INSTANCE.DeleteObject( nativeHandle );
    }
    
    public Pointer getHandle( )
    {
        return nativeHandle;
    }
}
