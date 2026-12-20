package com.group_finity.mascot;

import java.awt.Cursor;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionListener;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.ArrayList;
import java.util.ResourceBundle;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.sound.sampled.Clip;

import com.group_finity.mascot.behavior.Behavior;
import com.group_finity.mascot.environment.Area;
import com.group_finity.mascot.environment.MascotEnvironment;
import com.group_finity.mascot.exception.CantBeAliveException;
import com.group_finity.mascot.hotspot.Hotspot;
import com.group_finity.mascot.image.MascotImage;
import com.group_finity.mascot.image.TranslucentWindow;
import com.group_finity.mascot.menu.JLongMenu;
import com.group_finity.mascot.script.VariableMap;
import com.group_finity.mascot.sound.Sounds;

/**
 * Mascot object.
 *
 * The mascot represents the long-term, complex behavior and (@link Behavior),
 * Represents a short-term movements in the monotonous work with (@link Action).
 *
 * The mascot they have an internal timer, at a constant interval to call (@link Action).
 * (@link Action) is (@link #animate (Point, MascotImage, boolean)) method or by calling
 * To animate the mascot.
 *
 * (@link Action) or exits, the other at a certain time is called (@link Behavior), the next move to (@link Action).
 *
 * Original Author: Yuki Yamada of Group Finity (http://www.group-finity.com/Shimeji/)
 * Currently developed by Shimeji-ee Group.
 */
public class Mascot
{
    private static final long serialVersionUID = 1L;

    private static final Logger log = Logger.getLogger( Mascot.class.getName( ) );

    private static AtomicInteger lastId = new AtomicInteger( );

    private final int id;

    private String imageSet = "";
    /**
     * A window that displays the mascot.
     */
    private final TranslucentWindow window = NativeFactory.getInstance( ).newTransparentWindow( );

    /**
     * Managers are managing the mascot.
     */
    private Manager manager = null;

    /**
     * Mascot ground coordinates.
     * Or feet, for example, when part of the hand is hanging.
     */
    private Point anchor = new Point( 0, 0 );

    /**
     * Image to display.
     */
    private MascotImage image = null;

    /**
     * Whether looking right or left.
     * The original image is treated as left, true means picture must be inverted.
     */
    private boolean lookRight = false;

    /**
     * Object representing the long-term behavior.
     */
    private Behavior behavior = null;

    /**
     * Increases with each tick of the timer.
     */
    private int time = 0;

    /**
     * Whether the animation is running.
     */
    private boolean animating = true;

    private boolean paused = false;
    
    /**
     * Set by behaviours when the shimeji is being dragged by the mouse cursor, 
     * as opposed to hotspots or the like.
     */
    private boolean dragging = false;

    /**
     * When the shimeji left the screen (for example thrown out of it), the time
     * (System.currentTimeMillis) it comes back. 0 = it is on the screen.
     * While away it is hidden and does nothing.
     */
    private volatile long awayUntil = 0;

    /** What to do when the time away is over: put the shimeji back on the screen. */
    private Runnable comeBack = null;

    /**
     * Whether the shimeji has been on the screen at least once. A new shimeji starts
     * parked off the screen and is brought in by the "out of the screen" rule: that must
     * not count as leaving the screen.
     */
    private boolean seenOnScreen = false;

    /**
     * The anchor at the start of the last logic step. Between two steps the window is
     * drawn part way from here to the current anchor, so movement looks smooth while
     * speeds (in pixels per step) stay what the image set defines. null = jump straight there.
     */
    private Point renderFrom = null;

    /** Moves longer than this in one step are jumps (respawn, teleport): not smoothed. */
    private static final int MAX_SMOOTHED_STEP = 256;

    /**
     * How far the picture is moved sideways so that it does not show on the monitor next to his,
     * now and at the start of the last logic step (see besideSeam).
     */
    private int seamShift = 0;
    private int seamShiftFrom = 0;

    /** How fast the picture slides to the other side of the line between two monitors, per step. */
    private static final int SEAM_STEP = 16;

    private MascotEnvironment environment = new MascotEnvironment( this );

    private String sound = null;
    
    protected DebugWindow debugWindow = null;
    
    private ArrayList<String> affordances = new ArrayList( 5 );
    
    private ArrayList<Hotspot> hotspots = new ArrayList( 5 );
    
    /**
     * Set by behaviours when the user has triggered a hotspot on this shimeji, 
     * so that the shimeji knows to check for any new hotspots that emerge while 
     * the mouse is held down.
     */
    private Point cursor = null;
    
    private VariableMap variables = null;

    public Mascot( final String imageSet )
    {
        id = lastId.incrementAndGet( );
        this.imageSet = imageSet;

        log.log( Level.INFO, "Created a mascot ({0})", this );

        // Always show on top
        getWindow( ).setAlwaysOnTop( true );

        // Register the mouse handler
        getWindow( ).asComponent( ).addMouseListener( new MouseAdapter( )
        {
            @Override
            public void mousePressed( final MouseEvent e )
            {
                Mascot.this.mousePressed( e );
            }

            @Override
            public void mouseReleased( final MouseEvent e )
            {
                Mascot.this.mouseReleased( e );
            }
        } );
        getWindow( ).asComponent( ).addMouseMotionListener( new MouseMotionListener( )
        {
            @Override
            public void mouseMoved( final MouseEvent e )
            {
                if( paused )
                    refreshCursor( false );
                else
                {
                    if( isHotspotClicked( ) )
                        setCursorPosition( e.getPoint( ) );
                    else
                        refreshCursor( e.getPoint( ) );
                }
            }

            @Override
            public void mouseDragged( final MouseEvent e )
            {
                if( paused )
                    refreshCursor( false );
                else
                {
                    if( isHotspotClicked( ) )
                        setCursorPosition( e.getPoint( ) );
                    else
                        refreshCursor( e.getPoint( ) );
                }
            }
        } );
        acceptFiles( );
    }

    /** Files can be dropped on the shimeji: it offers to send them. */
    private void acceptFiles( )
    {
        new java.awt.dnd.DropTarget( getWindow( ).asComponent( ), java.awt.dnd.DnDConstants.ACTION_COPY, new java.awt.dnd.DropTargetAdapter( )
        {
            @Override
            public void dragEnter( final java.awt.dnd.DropTargetDragEvent event )
            {
                if( !event.isDataFlavorSupported( java.awt.datatransfer.DataFlavor.javaFileListFlavor ) )
                {
                    event.rejectDrag( );
                }
            }

            @Override
            @SuppressWarnings( "unchecked" )
            public void drop( final java.awt.dnd.DropTargetDropEvent event )
            {
                if( !event.isDataFlavorSupported( java.awt.datatransfer.DataFlavor.javaFileListFlavor ) )
                {
                    event.rejectDrop( );
                    return;
                }
                event.acceptDrop( java.awt.dnd.DnDConstants.ACTION_COPY );
                try
                {
                    final java.util.List<java.io.File> files = java.util.List.copyOf( (java.util.List<java.io.File>)event.getTransferable( )
                            .getTransferData( java.awt.datatransfer.DataFlavor.javaFileListFlavor ) );
                    event.dropComplete( true );
                    SwingUtilities.invokeLater( ( ) -> com.group_finity.mascot.assistant.Assistant.filesDropped( Mascot.this, files ) );
                }
                catch( final java.io.IOException | java.awt.datatransfer.UnsupportedFlavorException e )
                {
                    log.log( Level.INFO, "Could not read the dropped files", e );
                    event.dropComplete( false );
                }
            }
        }, true );
    }

    @Override
    public String toString( )
    {
        return "mascot" + id;
    }

    private void mousePressed( final MouseEvent event )
    {
        // Switch to drag the animation when the mouse is down
        if( !isPaused( ) && !talking && getBehavior( ) != null )
        {
            try
            {
                getBehavior( ).mousePressed( event );
            }
            catch( final CantBeAliveException e )
            {
                log.log( Level.SEVERE, "Fatal Error", e );
                Main.showError( Main.getInstance( ).getLanguageBundle( ).getString( "SevereShimejiErrorErrorMessage" ), e );
                dispose( );
            }
        }
    }

    private void mouseReleased(final MouseEvent event)
    {
        if( event.isPopupTrigger( ) )
        {
            SwingUtilities.invokeLater( new Runnable( )
            {
                @Override
                public void run( )
                {
                    showPopup( event.getX( ), event.getY( ) );
                }
            } );
        }
        else
        {
            if( !isPaused( ) && !talking && getBehavior( ) != null )
            {
                try
                {
                    getBehavior( ).mouseReleased( event );
                }
                catch( final CantBeAliveException e )
                {
                    log.log( Level.SEVERE, "Fatal Error", e );
                    Main.showError( Main.getInstance( ).getLanguageBundle( ).getString( "SevereShimejiErrorErrorMessage" ), e );
                    dispose( );
                }
            }
        }
    }

    private void showPopup( final int x, final int y )
    {
        final JPopupMenu popup = new JPopupMenu( );
        final ResourceBundle languageBundle = Main.getInstance( ).getLanguageBundle( );

        popup.addPopupMenuListener( new PopupMenuListener( )
        {
            @Override
            public void popupMenuCanceled( final PopupMenuEvent e )
            {
            }

            @Override
            public void popupMenuWillBecomeInvisible( final PopupMenuEvent e )
            {
                setAnimating( true );
            }

            @Override
            public void popupMenuWillBecomeVisible( final PopupMenuEvent e )
            {
                setAnimating( false );
            }
        } );

        // "Another One!" menu item
        final JMenuItem increaseMenu = new JMenuItem( languageBundle.getString( "CallAnother" ) );
        increaseMenu.addActionListener( new ActionListener( )
        {
            public void actionPerformed( final ActionEvent event )
            {
                Main.getInstance( ).createMascot( imageSet );
            }
        } );

        // "Bye Bye!" menu item
        final JMenuItem disposeMenu = new JMenuItem( languageBundle.getString( "Dismiss" ) );
        disposeMenu.addActionListener( new ActionListener( )
        {
            @Override
            public void actionPerformed( final ActionEvent e )
            {
                dispose( );
            }
        } );

        // "Follow Mouse!" Menu item
        final JMenuItem gatherMenu = new JMenuItem( languageBundle.getString( "FollowCursor" ) );
        gatherMenu.addActionListener( new ActionListener( )
        {
            public void actionPerformed( final ActionEvent event )
            {
                getManager( ).setBehaviorAll( Main.getInstance( ).getConfiguration(imageSet), Main.BEHAVIOR_GATHER, imageSet );
            }
        } );

        // "Reduce to One!" menu item
        final JMenuItem oneMenu = new JMenuItem( languageBundle.getString( "DismissOthers" ) );
        oneMenu.addActionListener( new ActionListener( )
        {
            public void actionPerformed( final ActionEvent event )
            {
                getManager( ).remainOne( imageSet );
            }
        } );

        // "Reduce to One!" menu item
        final JMenuItem onlyOneMenu = new JMenuItem( languageBundle.getString( "DismissAllOthers" ) );
        onlyOneMenu.addActionListener( new ActionListener( )
        {
            public void actionPerformed( final ActionEvent event )
            {
                getManager( ).remainOne( Mascot.this );
            }
        } );

        // "Restore IE!" menu item
        final JMenuItem restoreMenu = new JMenuItem( languageBundle.getString( "RestoreWindows" ) );
        restoreMenu.addActionListener( new ActionListener( )
        {
            public void actionPerformed( final ActionEvent event )
            {
                NativeFactory.getInstance( ).getEnvironment( ).restoreIE( );
            }
        } );

        // Debug menu item
        final JMenuItem debugMenu = new JMenuItem( languageBundle.getString( "RevealStatistics" ) );
        debugMenu.addActionListener( new ActionListener( )
        {
            public void actionPerformed( final ActionEvent event )
            {
                if( debugWindow == null )
                {
                    debugWindow = new DebugWindow( );
                    //debugWindow.setIcon
                }
                debugWindow.setVisible( true );
            }
        } );
        
        // "Bye Everyone!" menu item
        final JMenuItem closeMenu = new JMenuItem( languageBundle.getString( "DismissAll" ) );
        closeMenu.addActionListener( new ActionListener( )
        {
            public void actionPerformed( final ActionEvent e )
            {
                Main.getInstance( ).exit( );
            }
        } );

        // "Paused" Menu item
        final JMenuItem pauseMenu = new JMenuItem( isAnimating( ) ? languageBundle.getString( "PauseAnimations" ) : languageBundle.getString( "ResumeAnimations" ) );
        pauseMenu.addActionListener( new ActionListener( )
        {
            public void actionPerformed( final ActionEvent event )
            {
                Mascot.this.setPaused( !Mascot.this.isPaused( ) );
            }
        } );
        
        JLongMenu allowedSubmenu = new JLongMenu( languageBundle.getString( "AllowedBehaviours" ), 30 );
        // "Disable Breeding" menu item
        final JCheckBoxMenuItem breedingMenu = new JCheckBoxMenuItem( languageBundle.getString( "BreedingCloning" ), Main.getInstance( ).getMascotBooleanSetting( "Breeding", Mascot.this ) );
        breedingMenu.addItemListener( new ItemListener( )
        {
            public void itemStateChanged( final ItemEvent e )
            {
                Main.getInstance( ).setMascotBooleanSetting( "Breeding", Mascot.this, !Main.getInstance( ).getMascotBooleanSetting( "Breeding", Mascot.this ) );
            }
        } );
        
        // "Disable Breeding Transient" menu item
        final JCheckBoxMenuItem transientMenu = new JCheckBoxMenuItem( languageBundle.getString( "BreedingTransient" ), Main.getInstance( ).getMascotBooleanSetting( "Transients", Mascot.this ) );
        transientMenu.addItemListener( new ItemListener( )
        {
            public void itemStateChanged( final ItemEvent e )
            {
                Main.getInstance( ).setMascotBooleanSetting( "Transients", Mascot.this, !Main.getInstance( ).getMascotBooleanSetting( "Transients", Mascot.this ) );
            }
        } );
        
        // "Disable Transformations" menu item
        final JCheckBoxMenuItem transformationMenu = new JCheckBoxMenuItem( languageBundle.getString( "Transformation" ), Main.getInstance( ).getMascotBooleanSetting( "Transformation", Mascot.this ) );
        transformationMenu.addItemListener( new ItemListener( )
        {
            public void itemStateChanged( final ItemEvent e )
            {
                Main.getInstance( ).setMascotBooleanSetting( "Transformation", Mascot.this, !Main.getInstance( ).getMascotBooleanSetting( "Transformation", Mascot.this ) );
            }
        } );

        // "Throwing Windows" menu item
        final JCheckBoxMenuItem throwingMenu = new JCheckBoxMenuItem( languageBundle.getString( "ThrowingWindows" ), Main.getInstance( ).getMascotBooleanSetting( "Throwing", Mascot.this ) );
        throwingMenu.addItemListener( new ItemListener( )
        {
            public void itemStateChanged( final ItemEvent e )
            {
                Main.getInstance( ).setMascotBooleanSetting( "Throwing", Mascot.this, !Main.getInstance( ).getMascotBooleanSetting( "Throwing", Mascot.this ) );
            }
        } );

        // "Mute Sounds" menu item
        final JCheckBoxMenuItem soundsMenu = new JCheckBoxMenuItem( languageBundle.getString( "SoundEffects" ), Main.getInstance( ).getMascotBooleanSetting( "Sounds", Mascot.this ) );
        soundsMenu.addItemListener( new ItemListener( )
        {
            public void itemStateChanged( final ItemEvent e )
            {
                Main.getInstance( ).setMascotBooleanSetting( "Sounds", Mascot.this, !Main.getInstance( ).getMascotBooleanSetting( "Sounds", Mascot.this ) );
            }
        } );

        // "Multiscreen" menu item
        final JCheckBoxMenuItem multiscreenMenu = new JCheckBoxMenuItem( languageBundle.getString( "Multiscreen" ), Main.getInstance( ).getMascotBooleanSetting( "Multiscreen", Mascot.this ) );
        multiscreenMenu.addItemListener( new ItemListener( )
        {
            public void itemStateChanged( final ItemEvent e )
            {
                Main.getInstance( ).setMascotBooleanSetting( "Multiscreen", Mascot.this, !Main.getInstance( ).getMascotBooleanSetting( "Multiscreen", Mascot.this ) );
            }
        } );
        
        // Only one Shimeji: no cloning toggles (Breeding and Transients are always off)
        allowedSubmenu.add( transformationMenu );
        allowedSubmenu.add( throwingMenu );
        allowedSubmenu.add( soundsMenu );
        allowedSubmenu.add( multiscreenMenu );

        // Add the Behaviors submenu.  Currently slightly buggy, sometimes the menu ghosts.
        JLongMenu submenu = new JLongMenu( languageBundle.getString( "SetBehaviour" ), 30 );
        // The MenuScroller would look better than the JLongMenu, but the initial positioning is not working correctly.
        //MenuScroller.setScrollerFor(submenu, 30, 125);
        submenu.setAutoscrolls( true );
        JMenuItem item;
        JCheckBoxMenuItem toggleItem;
        boolean hasToggleableBehaviours = false;
        final com.group_finity.mascot.config.Configuration config = Main.getInstance( ).getConfiguration( getImageSet( ) );
        for( String behaviorName : config.getBehaviorNames( ) )
        {
            final String command = behaviorName;
            try
            {
                String caption = behaviorName.replaceAll( "([a-z])(IE)?([A-Z])", "$1 $2 $3" ).replaceAll( "  ", " " );
                if( !config.isBehaviorHidden( command ) )
                {
                    if( config.isBehaviorEnabled( command, Mascot.this ) && !command.contains( "/" ) )
                    {
                        item = new JMenuItem( languageBundle.containsKey( behaviorName ) ? 
                                              languageBundle.getString( behaviorName ) : 
                                              caption );
                        item.addActionListener( new ActionListener( )
                        {
                            @Override
                            public void actionPerformed( final ActionEvent e )
                            {
                                try
                                {	
                                    setBehavior( config.buildBehavior( command ) );
                                }
                                catch( Exception err )
                                {
                                    log.log( Level.SEVERE, "Error ({0})", this );
                                    Main.showError( languageBundle.getString( "CouldNotSetBehaviourErrorMessage" ), err );
                                }
                            }
                        } );
                        submenu.add( item );
                    }
                }
                    
                if( config.isBehaviorToggleable( command ) && !command.contains( "/" ) )
                {
                    if( !hasToggleableBehaviours )
                    {
                        hasToggleableBehaviours = true;
                        allowedSubmenu.add( new JSeparator( ) );
                    }
                    
                    toggleItem = new JCheckBoxMenuItem( languageBundle.containsKey( behaviorName ) ?
                                                        languageBundle.getString( behaviorName ) :
                                                        caption, config.isBehaviorEnabled( command, Mascot.this ) );
                    toggleItem.addItemListener( new ItemListener( )
                    {
                        public void itemStateChanged( final ItemEvent e )
                        {
                            Main.getInstance( ).setMascotBehaviorEnabled( command, Mascot.this, !config.isBehaviorEnabled( command, Mascot.this ) );
                        }
                    } );
                    allowedSubmenu.add( toggleItem );
                }
            }
            catch( Exception err )
            {
                // just skip if something goes wrong
            }
        }

        // "Reset to Default" menu item
        final JMenuItem resetMenu = new JMenuItem( languageBundle.getString( "Reset" ) );
        resetMenu.addActionListener( new ActionListener( )
        {
            public void actionPerformed( final ActionEvent event )
            {
                Main.getInstance( ).resetMascotSettings( Mascot.this );
            }
        } );
        allowedSubmenu.add( new JSeparator( ) );
        allowedSubmenu.add( resetMenu );

        // Only one Shimeji: no "call another" nor "dismiss the others"
        // Gestures: the same ones it does when it talks, to see whenever you want
        final JLongMenu gestureMenu = new JLongMenu( languageBundle.containsKey( "Gestures" ) ? languageBundle.getString( "Gestures" ) : "Gestures", 40 );
        config.getBehaviorNames( ).stream( ).filter( name -> name.startsWith( GESTURE ) )
              .map( name -> new String[ ] { languageBundle.containsKey( name ) ? languageBundle.getString( name ) : name.substring( GESTURE.length( ) ), name } )
              .sorted( java.util.Comparator.comparing( ( String[ ] entry ) -> entry[ 0 ], java.text.Collator.getInstance( ) ) ).forEach( entry ->
        {
            final JMenuItem gestureItem = new JMenuItem( entry[ 0 ] );
            gestureItem.addActionListener( event -> gesture( entry[ 1 ].substring( GESTURE.length( ) ), false ) );
            gestureMenu.add( gestureItem );
        } );
        // Password lock: set up by talking to the shimeji, and switched on or off
        JMenuItem lockSetupMenu = null;
        JCheckBoxMenuItem lockEnabledMenu = null;
        if( com.group_finity.mascot.lock.LockService.isSupported( ) )
        {
            lockSetupMenu = new JMenuItem( languageBundle.getString( "LockSetup" ) );
            lockSetupMenu.addActionListener( event -> com.group_finity.mascot.lock.LockService.setup( Mascot.this ) );
            final JCheckBoxMenuItem lockOn = new JCheckBoxMenuItem( languageBundle.getString( "LockEnabled" ),
                                                                     com.group_finity.mascot.lock.LockService.isEnabled( ) );
            lockOn.setEnabled( com.group_finity.mascot.lock.LockService.hasPassword( ) );
            lockOn.addItemListener( event -> com.group_finity.mascot.lock.LockService.setEnabled( lockOn.isSelected( ) ) );
            lockEnabledMenu = lockOn;
        }
        closeMenu.setIcon( new com.group_finity.mascot.menu.MenuIcon( 0x2715, Float.parseFloat( Main.getInstance( ).getProperties( ).getProperty( "MenuDPI", "96" ) ) / 96 ) );

        // What is used most first, the shimeji's own things in a submenu (see AssistantMenu)
        com.group_finity.mascot.assistant.AssistantMenu.fill( popup, Mascot.this, new com.group_finity.mascot.assistant.AssistantMenu.ShimejiItems(
                gatherMenu, gestureMenu, submenu, pauseMenu, allowedSubmenu, restoreMenu, debugMenu, lockSetupMenu, lockEnabledMenu, closeMenu ) );

        getWindow( ).asComponent( ).requestFocus( );
                
        // lightweight popups expect the shimeji window to draw them if they fall inside the shimeji window boundary
        // as the shimeji window can't support this we need to set them to heavyweight
        popup.setLightWeightPopupEnabled( false );
        popup.show( getWindow( ).asComponent( ), x, y );
        PopupCloser.watch( popup );
    }

    /**
     * Sends the shimeji away: it disappears and does nothing until the time is over,
     * then runs the given action, which must put it back on the screen.
     */
    public void goAway( final long millis, final Runnable comeBackAction )
    {
        comeBack = comeBackAction;
        awayUntil = System.currentTimeMillis( ) + Math.max( 1, millis );
        setDragging( false );
        setCursorPosition( null );
        log.log( Level.INFO, "Left the screen, back in {0} s ({1})", new Object[ ] { millis / 1000, this } );
    }

    public boolean isAway( )
    {
        return awayUntil > 1; // 1 = called back, coming at the next tick
    }

    public boolean wasSeenOnScreen( )
    {
        return seenOnScreen;
    }

    /**
     * While the shimeji is talking (a speech bubble next to it) it stands still where it
     * is, without touching the user's own pause setting. If it is falling or held by the
     * mouse, or still on its way in, it stops only when it is on the ground.
     */
    private volatile boolean talking = false;
    /** Ticks left to stand up after landing while talking. */
    private volatile int standingUp;

    public void setTalking( final boolean talking )
    {
        this.talking = talking;
        if( !talking )
        {
            talkGesture = null;
            pendingGesture = null;
        }
    }

    // ---------------------------------------------------------------- gestures

    /** Behaviours of the image set for gestures: this, then the name ("gesture-email"). */
    public static final String GESTURE = "gesture-";

    /** The gesture of what is being said, done again if it falls meanwhile. */
    private volatile String talkGesture;
    /** Waiting for the shimeji to be on the ground. */
    private volatile String pendingGesture;
    private volatile boolean pendingHold;
    /** The gesture being done, or null. */
    private volatile Behavior gesturing;
    private volatile boolean holdGesture;

    /**
     * Does a gesture ("email", "pensando"); from a wall, the ceiling or the air it comes down
     * first. While it talks, the gesture lasts until it stops talking.
     *
     * @param hold goes on until something else happens to it (sleeping, reading)
     * @return false if the image set has no such gesture
     */
    public boolean gesture( final String name, final boolean hold )
    {
        if( name == null || !hasGesture( name ) )
        {
            return false;
        }
        if( talking )
        {
            talkGesture = name;
        }
        pendingHold = hold;
        pendingGesture = name;
        return true;
    }

    public boolean hasGesture( final String name )
    {
        final com.group_finity.mascot.config.Configuration config = Main.getInstance( ).getConfiguration( getImageSet( ) );
        return config != null && config.getBehaviorNames( ).contains( GESTURE + name );
    }

    /** The gesture goes on and on (used by its Duration in actions.xml). */
    public boolean isPosing( )
    {
        return gesturing != null && gesturing == behavior && ( talking || holdGesture );
    }

    private boolean isGesturing( )
    {
        return pendingGesture != null || ( gesturing != null && gesturing == behavior );
    }

    /** Starts the gesture that is waiting, or brings the shimeji down to do it. */
    private void startGesture( )
    {
        final String name = pendingGesture;
        if( name == null || isDragging( ) )
        {
            return;
        }
        final Point at = getAnchor( );
        final Area window = getEnvironment( ).getActiveIE( );
        final Area screen = getEnvironment( ).getWorkArea( );
        if( getEnvironment( ).getFloor( ).isOn( at ) || window.getTopBorder( ).isOn( at ) )
        {
            pendingGesture = null;
            final com.group_finity.mascot.config.Configuration config = Main.getInstance( ).getConfiguration( getImageSet( ) );
            try
            {
                final Behavior next = config.buildBehavior( GESTURE + name, this );
                // Set before it starts: how long it lasts depends on isPosing
                holdGesture = pendingHold;
                gesturing = next;
                setBehavior( next );
            }
            catch( final Exception e )
            {
                log.log( Level.WARNING, "Gesture " + name + " not started", e );
            }
        }
        else if( isFallingOrHeld( ) )
        {
            return;
        }
        else if( getEnvironment( ).getCeiling( ).isOn( at ) || window.getBottomBorder( ).isOn( at ) )
        {
            tryBehaviors( "FallFromCeiling", "Fall" );
        }
        else if( screen.getLeftBorder( ).isOn( at ) || screen.getRightBorder( ).isOn( at )
                 || window.getLeftBorder( ).isOn( at ) || window.getRightBorder( ).isOn( at ) )
        {
            tryBehaviors( "FallFromWall", "Fall" );
        }
        else
        {
            tryBehaviors( "Fall" );
        }
    }

    public boolean isTalking( )
    {
        return talking;
    }

    /** Makes the shimeji run to the mouse cursor (its "ChaseMouse" behaviour). */
    public boolean chaseMouse( )
    {
        final com.group_finity.mascot.config.Configuration config = Main.getInstance( ).getConfiguration( getImageSet( ) );
        try
        {
            setBehavior( config.buildBehavior( config.getSchema( ).getString( Main.BEHAVIOR_GATHER ), this ) );
            return true;
        }
        catch( final Exception e )
        {
            log.log( Level.WARNING, "Could not make the shimeji run to the cursor", e );
            return false;
        }
    }

    /** Shakes the shimeji where it is for a moment (someone called its attention, like the old MSN). */
    public void shake( )
    {
        final java.awt.Component component = getWindow( ).asComponent( );
        if( !component.isVisible( ) )
        {
            return;
        }
        final boolean wasTalking = isTalking( );
        setTalking( true );
        final java.awt.Point start = component.getLocation( );
        final int[ ] step = { 0 };
        final javax.swing.Timer timer = new javax.swing.Timer( 30, null );
        timer.addActionListener( e ->
        {
            step[ 0 ]++;
            if( step[ 0 ] > 20 )
            {
                timer.stop( );
                component.setLocation( start );
                setTalking( wasTalking );
                return;
            }
            component.setLocation( start.x + ( step[ 0 ] % 2 == 0 ? 10 : -10 ), start.y + ( step[ 0 ] % 4 < 2 ? 3 : -3 ) );
        } );
        timer.start( );
    }

    /** Puts the shimeji's window back above the taskbar and other always-on-top windows. */
    public void keepOnTop( )
    {
        getWindow( ).keepOnTop( );
    }

    /**
     * Starts the first of these behaviours that this shimeji's image set has (image sets
     * name them differently).
     */
    public boolean tryBehaviors( final String... names )
    {
        final com.group_finity.mascot.config.Configuration config = Main.getInstance( ).getConfiguration( getImageSet( ) );
        for( final String name : names )
        {
            if( !config.getBehaviorNames( ).contains( name ) )
            {
                continue;
            }
            try
            {
                setBehavior( config.buildBehavior( name, this ) );
                return true;
            }
            catch( final Exception e )
            {
                log.log( Level.FINE, "Behaviour " + name + " not started", e );
            }
        }
        return false;
    }

    /** Where the shimeji is on the screen (its window), or null if it is not shown. */
    public Rectangle getScreenBounds( )
    {
        final java.awt.Component component = getWindow( ).asComponent( );
        return component.isVisible( ) ? component.getBounds( ) : null;
    }

    public void markSeenOnScreen( )
    {
        seenOnScreen = true;
    }

    /**
     * Puts the shimeji holding onto the right edge of the screen that contains x,
     * with its feet at height y: where it was peeking in while it gave a message. If its image set has
     * no "HoldOntoWall" behaviour it falls from there instead.
     */
    public void holdOntoRightWall( final int x, final int y )
    {
        // Set the anchor twice: the first one (x, a point inside the wanted screen) picks
        // the screen, the second sits exactly on that screen's right edge
        setAnchor( new Point( x, y ) );
        setAnchor( new Point( getEnvironment( ).getWorkArea( ).getRight( ), y ) );
        setLookRight( true );

        final com.group_finity.mascot.config.Configuration config = Main.getInstance( ).getConfiguration( getImageSet( ) );
        try
        {
            setBehavior( config.buildBehavior( "HoldOntoWall" ) );
        }
        catch( final Exception wallError )
        {
            try
            {
                setBehavior( config.buildBehavior( config.getSchema( ).getString( "Fall" ) ) );
            }
            catch( final Exception fallError )
            {
                log.log( Level.SEVERE, "Could not put the shimeji back after a message", fallError );
                dispose( );
            }
        }
    }

    /** Ends the time away now: the shimeji comes back at the next tick. */
    public void callBack( )
    {
        if( awayUntil != 0 )
        {
            awayUntil = 1;
        }
    }

    void tick( )
    {
        if( awayUntil != 0 )
        {
            if( System.currentTimeMillis( ) < awayUntil )
            {
                return;
            }
            awayUntil = 0;
            final Runnable action = comeBack;
            comeBack = null;
            if( action != null )
            {
                log.log( Level.INFO, "Back on the screen ({0})", this );
                action.run( );
            }
        }

        if( isAnimating( ) )
        {
            // Where this step starts; frames until the next step are drawn from here to the new anchor
            renderFrom = new Point( getAnchor( ) );
            if( getBehavior( ) != null )
            {
                startGesture( );
                final boolean landing = talking && isFallingOrHeld( );
                standingUp = Math.max( 0, standingUp - 1 );
                try
                {
                    getBehavior( ).next( );
                    if( landing && !isFallingOrHeld( ) && talkGesture != null )
                    {
                        pendingGesture = talkGesture;
                    }
                    else if( landing && !isFallingOrHeld( ) )
                    {
                        tryBehaviors( "StandUp", "SitDown" );
                        standingUp = 4;
                    }
                }
                catch( final CantBeAliveException e )
                {
                    log.log( Level.SEVERE, "Fatal Error.", e );
                    Main.showError( Main.getInstance( ).getLanguageBundle( ).getString( "CouldNotGetNextBehaviourErrorMessage" ), e );
                    dispose( );
                }

                setTime( getTime( ) + 1 );
            }
            
            if( debugWindow != null )
            {
                debugWindow.setBehaviour( getBehavior( ).toString( ).substring( 9, getBehavior( ).toString( ).length( ) - 1 ).replaceAll( "([a-z])(IE)?([A-Z])", "$1 $2 $3" ).replaceAll( "  ", " " ) );
                debugWindow.setVariables( variables != null ? variables.getRawMap( ) : null );
                debugWindow.setShimejiX( anchor.x );
                debugWindow.setShimejiY( anchor.y );
                
                Area workArea = environment.getWorkArea( );
                debugWindow.setEnvironmentX( workArea.getLeft( ) );
                debugWindow.setEnvironmentY( workArea.getTop( ) );
                debugWindow.setEnvironmentWidth( workArea.getWidth( ) );
                debugWindow.setEnvironmentHeight( workArea.getHeight( ) );
                
                Area activeWindow = environment.getActiveIE( );
                debugWindow.setWindowTitle( environment.getActiveIETitle( ) );
                debugWindow.setWindowX( activeWindow.getLeft( ) );
                debugWindow.setWindowY( activeWindow.getTop( ) );
                debugWindow.setWindowWidth( activeWindow.getWidth( ) );
                debugWindow.setWindowHeight( activeWindow.getHeight( ) );
            }
        }
    }

    /**
     * Window bounds for a frame part way through the current step: progress 0 = where
     * the step started, 1 = the current anchor. Dragging and long jumps are not smoothed.
     */
    private Rectangle renderBounds( final float progress )
    {
        final Rectangle target = getBounds( );
        final Point from = renderFrom;
        if( from == null || isDragging( ) || getImage( ) == null )
        {
            return target;
        }
        final int dx = getAnchor( ).x + seamShift - from.x - seamShiftFrom;
        final int dy = getAnchor( ).y - from.y;
        if( Math.abs( dx ) > MAX_SMOOTHED_STEP || Math.abs( dy ) > MAX_SMOOTHED_STEP )
        {
            return target;
        }
        final float remaining = 1f - Math.max( 0f, Math.min( 1f, progress ) );
        target.translate( -Math.round( dx * remaining ), -Math.round( dy * remaining ) );
        return target;
    }

    /**
     * A frame between two logic steps: only moves the window part way along the step
     * (the picture does not change between steps).
     */
    public void frame( final float progress )
    {
        if( isAway( ) || !isAnimating( ) || getImage( ) == null || !getWindow( ).asComponent( ).isVisible( ) )
        {
            return;
        }
        final Rectangle bounds = renderBounds( progress );
        final java.awt.Component component = getWindow( ).asComponent( );
        if( component.getX( ) != bounds.x || component.getY( ) != bounds.y )
        {
            component.setLocation( bounds.x, bounds.y );
        }
    }

    /**
     * On a wall the picture goes a little past the anchor. At the edge of the screen that is not seen,
     * but between two monitors it showed on the other one: there the whole picture stays on his side.
     * Says how far it has to move (0: nowhere near another monitor).
     */
    private int besideSeam( )
    {
        if( isDragging( ) || environment == null || getImage( ) == null )
        {
            return 0;
        }
        final com.group_finity.mascot.environment.Area work = environment.getWorkArea( );
        final Point at = getAnchor( );
        final int left = at.x - getImage( ).getCenter( ).x + getImage( ).getDrawnLeft( );
        final int right = at.x - getImage( ).getCenter( ).x + getImage( ).getDrawnRight( );
        if( right > work.getRight( ) && at.x <= work.getRight( ) && isMonitorBeside( work, true ) )
        {
            return work.getRight( ) - right;
        }
        if( left < work.getLeft( ) && at.x >= work.getLeft( ) && isMonitorBeside( work, false ) )
        {
            return work.getLeft( ) - left;
        }
        return 0;
    }

    private boolean isMonitorBeside( final com.group_finity.mascot.environment.Area work, final boolean onTheRight )
    {
        for( final com.group_finity.mascot.environment.Area other : environment.getComplexScreen( ).getAreas( ) )
        {
            // A taskbar on the side may be between the two areas
            final int gap = onTheRight ? other.getLeft( ) - work.getRight( ) : work.getLeft( ) - other.getRight( );
            if( gap >= 0 && gap <= 100 && getAnchor( ).y >= other.getTop( ) && getAnchor( ).y - getImage( ).getSize( ).height <= other.getBottom( ) )
            {
                return true;
            }
        }
        return false;
    }

    /** Once per step: going from one monitor to the other he slides over, instead of jumping. */
    private void updateSeamShift( )
    {
        final int wanted = besideSeam( );
        final Point from = renderFrom;
        final boolean jumped = from == null || Math.abs( getAnchor( ).x - from.x ) > MAX_SMOOTHED_STEP;
        seamShiftFrom = seamShift;
        seamShift = isDragging( ) || jumped ? wanted
                  : seamShift + Math.max( -SEAM_STEP, Math.min( SEAM_STEP, wanted - seamShift ) );
        if( Math.abs( wanted - seamShiftFrom ) <= 4 && getAnchor( ).x == ( from == null ? getAnchor( ).x : from.x ) )
        {
            // Climbing, each drawing is a pixel or two wider or narrower: the new one is right from the start
            seamShiftFrom = seamShift;
        }
    }

    public void apply( )
    {
        if( isAway( ) )
        {
            if( getWindow( ).asComponent( ).isVisible( ) )
            {
                getWindow( ).asComponent( ).setVisible( false );
            }
            return;
        }

        if (isAnimating())
        {
            // Make sure there's an image
            if (getImage() != null)
            {
                // Start of a step: the new pose, drawn where the step starts (renderBounds at 0);
                // the frames until the next step carry it to the new anchor
                updateSeamShift( );
                final Rectangle bounds = renderBounds( 0f );

                // Set Images
                getWindow().setImage(getImage().getImage());

                // Display
                if (!getWindow().asComponent().isVisible())
                {
                    getWindow().asComponent().setBounds(bounds);
                    getWindow().asComponent().setVisible(true);
                }

                // Move and redraw together
                getWindow().showAt(bounds);
            }
            else
            {
                if( getWindow().asComponent().isVisible() )
                {
                    getWindow().asComponent().setVisible(false);
                }
            }
            
            // play sound if requested
            if( Main.getInstance( ).getMascotBooleanSetting( "Sounds", this ) && sound != null && Sounds.contains( sound ) )
            {
                synchronized( log )
                {
                    Clip clip = Sounds.getSound( sound );
                    if( !clip.isRunning( ) )
                    {
                        clip.stop( );
                        clip.setMicrosecondPosition( 0 );
                        clip.start( );
                    }
                }
            }
        }
    }

    public void dispose( )
    {
        log.log( Level.INFO, "destroy mascot ({0})", this );
        
        if( debugWindow != null )
        {
            debugWindow.setVisible( false );
            debugWindow = null;
        }

        animating = false;
        getWindow( ).dispose( );
        affordances.clear( );
        if( getManager( ) != null )
        {
            getManager( ).remove( Mascot.this );
        }
    }
        
    private void refreshCursor( Point position )
    {
        boolean useHand = false;
        for( final Hotspot hotspot : hotspots )
        {
            if( hotspot.contains( this, position ) && 
                Main.getInstance( ).getConfiguration( imageSet ).isBehaviorEnabled( hotspot.getBehaviour( ), this ) )
            {
                useHand = true;
                break;
            }
        }

        refreshCursor( useHand );
    }
    
    private void refreshCursor( Boolean useHand )
    {
        getWindow( ).asComponent( ).setCursor( Cursor.getPredefinedCursor( useHand ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR ) );
    }
    
    public void bringToFront( )
    {
        window.bringToFront( );
    }

    public Manager getManager( )
    {
        return manager;
    }

    public void setManager( final Manager manager )
    {
        this.manager = manager;
    }

    public Point getAnchor( )
    {
        return anchor;
    }

    public void setAnchor( Point anchor )
    {
        this.anchor = anchor;
    }

    public MascotImage getImage( )
    {
        return image;
    }

    public void setImage( final MascotImage image )
    {
        this.image = image;
    }

    public boolean isLookRight( )
    {
        return lookRight;
    }

    public void setLookRight( final boolean lookRight )
    {
        this.lookRight = lookRight;
    }

    public Rectangle getBounds( )
    {
        if( getImage( ) != null )
        {
            // Central area of the window find the image coordinates and ground coordinates. The centre has already been adjusted for scaling
            final int top = getAnchor( ).y - getImage( ).getCenter( ).y;
            final int left = getAnchor( ).x - getImage( ).getCenter( ).x + seamShift;

            final Rectangle result = new Rectangle( left, top, getImage( ).getSize( ).width, getImage( ).getSize( ).height );

            return result;
        }
        else
        {
            // as we have no image let's return what we were last frame
            return getWindow( ).asComponent( ).getBounds( );
        }
    }

    public int getTime( )
    {
        return time;
    }

    private void setTime( final int time )
    {
        this.time = time;
    }

    public Behavior getBehavior( )
    {
        return behavior;
    }

    public void setBehavior( final Behavior behavior ) throws CantBeAliveException
    {
        this.behavior = behavior;
        this.behavior.init( this );
    }

    public int getCount( )
    {
        return manager != null ? getManager( ).getCount( imageSet ) : 0;
    }

    public int getTotalCount( )
    {
        return manager != null ? getManager( ).getCount( ) : 0;
    }

    private boolean isFallingOrHeld( )
    {
        return getBehavior( ) instanceof final com.group_finity.mascot.behavior.UserBehavior current && current.isFallingOrHeld( );
    }

    private boolean isAnimating( )
    {
        return animating && !paused && ( !talking || !seenOnScreen || standingUp > 0 || isFallingOrHeld( ) || isGesturing( ) );
    }

    private void setAnimating( final boolean animating )
    {
        this.animating = animating;
    }

    private TranslucentWindow getWindow( )
    {
        return this.window;
    }

    public MascotEnvironment getEnvironment( )
    {
        return environment;
    }

    public ArrayList<String> getAffordances( )
    {
	return affordances;
    }

    public ArrayList<Hotspot> getHotspots( )
    {
	return hotspots;
    }
        
    public void setImageSet( final String set )
    {
        imageSet = set;
    }

    public String getImageSet( )
    {
        return imageSet;
    }

    public String getSound( )
    {
        return sound;
    }

    public void setSound( final String name )
    {
        sound = name;
    }
    
    public boolean isPaused( )
    {
        return paused;
    }
    
    public void setPaused( final boolean paused )
    {
        this.paused = paused;
    }

    public boolean isDragging( )
    {
        return dragging;
    }

    public void setDragging( final boolean isDragging )
    {
        dragging = isDragging;
    }

    public boolean isHotspotClicked( )
    {
        return cursor != null;
    }
    
    public Point getCursorPosition( )
    {
        return cursor;
    }

    public void setCursorPosition( final Point point )
    {
        cursor = point;
        
        if( point == null )
            refreshCursor( false );
        else
            refreshCursor( point );
    }

    public VariableMap getVariables( )
    {
        if( variables == null )
            variables = new VariableMap( );
        return variables;
    }
}
