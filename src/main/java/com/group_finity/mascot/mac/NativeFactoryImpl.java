package com.group_finity.mascot.mac;

import java.awt.image.BufferedImage;

import com.group_finity.mascot.NativeFactory;
import com.group_finity.mascot.environment.Environment;
import com.group_finity.mascot.exception.OutOfMemoryException;
import com.group_finity.mascot.image.NativeImage;
import com.group_finity.mascot.image.TranslucentWindow;

public class NativeFactoryImpl extends NativeFactory
{
    private NativeFactory delegate = new com.group_finity.mascot.generic.NativeFactoryImpl( );
    private Environment environment = new MacEnvironment( );
    
    @Override
    public Environment getEnvironment( )
    {
        return this.environment;
    }

    @Override
    public NativeImage newNativeImage( final BufferedImage src, final boolean mirror ) throws OutOfMemoryException
    {
        return delegate.newNativeImage( src, mirror );
    }

    @Override
    public TranslucentWindow newTransparentWindow( )
    {
        return new MacTranslucentWindow( delegate );
    }
}
