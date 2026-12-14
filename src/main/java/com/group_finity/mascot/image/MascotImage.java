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

    public MascotImage( final NativeImage image, final Point center, final Dimension size )
    {
        this.image = image;
        this.center = center;
        this.size = size;
    }

    public MascotImage( final BufferedImage image, final Point center, final boolean mirror ) throws OutOfMemoryException
    {
        this( NativeFactory.getInstance( ).newNativeImage( image, mirror ), center, new Dimension( image.getWidth( ), image.getHeight( ) ) );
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
