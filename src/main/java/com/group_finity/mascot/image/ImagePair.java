package com.group_finity.mascot.image;

/**
 * Original Author: Yuki Yamada of Group Finity (http://www.group-finity.com/Shimeji/)
 * Currently developed by Shimeji-ee Group.
 */

public class ImagePair
{
    private final MascotImage leftImage;
    private final MascotImage rightImage;

    public ImagePair( final MascotImage leftImage, final MascotImage rightImage )
    {
        this.leftImage = leftImage;
        this.rightImage = rightImage;
    }

    public MascotImage getImage( final boolean lookRight )
    {
        return lookRight ? rightImage : leftImage;
    }

    public void dispose( )
    {
        leftImage.getImage( ).dispose( );
        rightImage.getImage( ).dispose( );
    }
}
