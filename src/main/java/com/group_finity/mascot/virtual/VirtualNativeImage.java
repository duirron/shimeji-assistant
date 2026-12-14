package com.group_finity.mascot.virtual;

import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.awt.image.ImageObserver;
import java.awt.image.ImageProducer;

import com.group_finity.mascot.image.NativeImage;

/**
 * Virtual desktop environment by Kilkakon
 * kilkakon.com
 */
class VirtualNativeImage implements NativeImage
{
    /**
     * Java Image object.
     */
    private final BufferedImage managedImage;

    public VirtualNativeImage( final BufferedImage image, final boolean mirror )
    {
        if( mirror )
        {
            final BufferedImage copy = new BufferedImage( image.getWidth( ), image.getHeight( ),
                                                          image.getType( ) == BufferedImage.TYPE_CUSTOM ? BufferedImage.TYPE_INT_ARGB : image.getType( ) );

            for( int y = 0; y < image.getHeight( ); ++y )
            {
                for( int x = 0; x < image.getWidth( ); ++x )
                {
                    copy.setRGB( copy.getWidth( ) - x - 1, y, image.getRGB( x, y ) );
                }
            }
            managedImage = copy;
        }
        else
            managedImage = image;
    }
    
    @Override
    public void dispose( )
    {
    }

    public void flush( )
    {
        managedImage.flush( );
    }

    public Graphics getGraphics( )
    {
        return managedImage.createGraphics( );
    }

    public int getHeight( )
    {
        return managedImage.getHeight( );
    }

    public int getWidth( )
    {
        return managedImage.getWidth( );
    }

    public int getHeight( final ImageObserver observer )
    {
        return managedImage.getHeight( observer );
    }

    public Object getProperty( final String name, final ImageObserver observer )
    {
        return managedImage.getProperty( name, observer );
    }

    public ImageProducer getSource( )
    {
        return managedImage.getSource( );
    }

    public int getWidth( final ImageObserver observer )
    {
        return managedImage.getWidth( observer );
    }

    BufferedImage getManagedImage( )
    {
        return managedImage;
    }
}
