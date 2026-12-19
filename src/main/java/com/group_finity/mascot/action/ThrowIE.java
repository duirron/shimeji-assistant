package com.group_finity.mascot.action;

import com.group_finity.mascot.Main;
import java.awt.Point;
import java.util.List;
import java.util.logging.Logger;

import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.environment.Area;
import com.group_finity.mascot.exception.LostGroundException;
import com.group_finity.mascot.exception.VariableException;
import com.group_finity.mascot.script.VariableMap;

/**
 * Original Author: Yuki Yamada of Group Finity (http://www.group-finity.com/Shimeji/)
 * Currently developed by Shimeji-ee Group.
 */
public class ThrowIE extends Animate
{
    private static final Logger log = Logger.getLogger( ThrowIE.class.getName( ) );

    public static final String PARAMETER_INITIALVX = "InitialVX";

    private static final int DEFAULT_INITIALVX = 32;

    public static final String PARAMETER_INITIALVY = "InitialVY";

    private static final int DEFAULT_INITIALVY = -10;

    public static final String PARAMETER_GRAVITY = "Gravity";

    private static final double DEFAULT_GRAVITY = 0.5;

    public ThrowIE( java.util.ResourceBundle schema, final List<Animation> animations, final VariableMap params )
    {
        super( schema, animations, params );
    }

    @Override
    public boolean hasNext( ) throws VariableException
    {
        if( !Main.getInstance( ).getMascotBooleanSetting( "Throwing", getMascot( ) ) )
            return false;

        final boolean ieVisible = getEnvironment( ).getActiveIE( ).isVisible( );

        return super.hasNext( ) && ieVisible;
    }

    @Override
    protected void tick( ) throws LostGroundException, VariableException
    {
        super.tick( );

        final Area activeIE = getEnvironment( ).getActiveIE( );

        if( activeIE.isVisible( ) )
        {
            final int dx = getMascot( ).isLookRight( ) ? getInitialVx( ) : -getInitialVx( );
            final Point to = new Point( activeIE.getLeft( ) + dx, activeIE.getTop( ) + getInitialVy( ) + (int)( getTime( ) * getGravity( ) ) );
            // Pushed to the side, not out of the screen: a piece of it always stays to be caught again
            final Area screen = getEnvironment( ).getScreen( );
            to.x = Math.max( screen.getLeft( ) - activeIE.getWidth( ) + KEEP, Math.min( screen.getRight( ) - KEEP, to.x ) );
            to.y = Math.max( screen.getTop( ), Math.min( screen.getBottom( ) - KEEP, to.y ) );
            getEnvironment( ).moveActiveIE( to );
        }
    }

    /** How much of a pushed window stays on the screen. */
    private static final int KEEP = 260;

    private int getInitialVx( ) throws VariableException
    {
        return eval( getSchema( ).getString( PARAMETER_INITIALVX ), Number.class, DEFAULT_INITIALVX ).intValue( );
    }

    private int getInitialVy( ) throws VariableException
    {
        return eval( getSchema( ).getString( PARAMETER_INITIALVY ), Number.class, DEFAULT_INITIALVY ).intValue( );
    }

    private double getGravity( ) throws VariableException
    {
        return eval( getSchema( ).getString( PARAMETER_GRAVITY ), Number.class, DEFAULT_GRAVITY ).doubleValue( );
    }
}
