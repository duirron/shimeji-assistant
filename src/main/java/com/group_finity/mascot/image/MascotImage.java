package com.group_finity.mascot.image;

import java.awt.Dimension;
import java.awt.Point;
import java.awt.image.BufferedImage;

import com.group_finity.mascot.NativeFactory;
import com.group_finity.mascot.exception.OutOfMemoryException;

/**
 * Original Author: Yuki Yamada of Group Finity (http://www.group-finity.com/Shimeji/)
 * Currently developed by Shimeji-ee Group.
 */

public class MascotImage
{
    private final NativeImage image;

    private final Point center;

    private final Dimension size;

    /** The first column of the drawing itself, and the one after its last (the picture has empty sides). */
    private final int drawnLeft;
    private final int drawnRight;

    private MascotImage( final NativeImage image, final Point center, final Dimension size, final int drawnLeft, final int drawnRight )
    {
        this.drawnLeft = drawnLeft;
        this.drawnRight = drawnRight;
        this.image = image;
        this.center = center;
        this.size = size;
    }

    public MascotImage( final BufferedImage image, final Point center, final boolean mirror ) throws OutOfMemoryException
    {
        this( NativeFactory.getInstance( ).newNativeImage( image, mirror ), center, new Dimension( image.getWidth( ), image.getHeight( ) ),
              mirror ? image.getWidth( ) - drawnEnd( image ) : drawnStart( image ),
              mirror ? image.getWidth( ) - drawnStart( image ) : drawnEnd( image ) );
    }

    private static boolean isDrawn( final BufferedImage image, final int x )
    {
        for( int y = 0; y < image.getHeight( ); ++y )
        {
            if( image.getRGB( x, y ) >>> 24 != 0 )
            {
                return true;
            }
        }
        return false;
    }

    private static int drawnStart( final BufferedImage image )
    {
        int x = 0;
        while( x < image.getWidth( ) && !isDrawn( image, x ) )
        {
            ++x;
        }
        return x < image.getWidth( ) ? x : 0;
    }

    private static int drawnEnd( final BufferedImage image )
    {
        int x = image.getWidth( );
        while( x > 0 && !isDrawn( image, x - 1 ) )
        {
            --x;
        }
        return x > 0 ? x : image.getWidth( );
    }

    public int getDrawnLeft( )
    {
        return drawnLeft;
    }

    public int getDrawnRight( )
    {
        return drawnRight;
    }

    public NativeImage getImage( )
    {
        return image;
    }

    public Point getCenter( )
    {
        return center;
    }

    public Dimension getSize( )
    {
        return size;
    }
}
