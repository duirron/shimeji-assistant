package com.group_finity.mascot.win;

import java.awt.image.BufferedImage;

import com.group_finity.mascot.NativeFactory;
import com.group_finity.mascot.environment.Environment;
import com.group_finity.mascot.exception.OutOfMemoryException;
import com.group_finity.mascot.image.NativeImage;
import com.group_finity.mascot.image.TranslucentWindow;

/**
 * Original Author: Yuki Yamada of Group Finity (http://www.group-finity.com/Shimeji/)
 * Currently developed by Shimeji-ee Group.
 */
public class NativeFactoryImpl extends NativeFactory
{
    private Environment environment = new WindowsEnvironment( );

    @Override
    public Environment getEnvironment( )
    {
        return this.environment;
    }

    @Override
    public NativeImage newNativeImage( final BufferedImage src, final boolean mirror ) throws OutOfMemoryException
    {
        return new WindowsNativeImage( src, mirror );
    }

    @Override
    public TranslucentWindow newTransparentWindow( )
    {
        return new WindowsTranslucentWindow( );
    }
}
