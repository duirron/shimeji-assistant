package com.group_finity.mascot;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.group_finity.mascot.config.Configuration;
import com.group_finity.mascot.exception.BehaviorInstantiationException;
import com.group_finity.mascot.exception.CantBeAliveException;
import java.awt.Point;

/**
 * 
 * Maintains a list of mascot, the object to time.
 * 
 * Original Author: Yuki Yamada of Group Finity (http://www.group-finity.com/Shimeji/)
 * Currently developed by Shimeji-ee Group.
 */
public class Manager {

	private static final Logger log = Logger.getLogger(Manager.class.getName());

	/**
	* Interval timer is running.
	*/
	public static final int TICK_INTERVAL = 40;

	/**
	 * Frames drawn per logic step. The logic (speeds, durations in the image sets) runs
	 * every TICK_INTERVAL ms as always; in between, windows are moved part way, so
	 * movement is drawn at 1000 / TICK_INTERVAL * FRAMES_PER_TICK = 75 frames a second.
	 */
	public static final int FRAMES_PER_TICK = 3;

	/**
	 * A list of mascot.
	 */
	private final List<Mascot> mascots = new ArrayList<Mascot>();

	/**
	* The mascot will be added later.
	* (@Link ConcurrentModificationException) to prevent the addition of the mascot (@link # tick ()) are each simultaneously reflecting.
	 */
	private final Set<Mascot> added = new LinkedHashSet<Mascot>();

	/**
	* The mascot will be added later.
	* (@Link ConcurrentModificationException) to prevent the deletion of the mascot (@link # tick ()) are each simultaneously reflecting.
	 */
	private final Set<Mascot> removed = new LinkedHashSet<Mascot>();

	private boolean exitOnLastRemoved = true;
	
	private Thread thread;

	public void setExitOnLastRemoved(boolean exitOnLastRemoved) {
		this.exitOnLastRemoved = exitOnLastRemoved;
	}

	public boolean isExitOnLastRemoved() {
		return exitOnLastRemoved;
	}

	public Manager() {

		new Thread() {
			{
				this.setDaemon(true);
				this.start();
			}

			@Override
			public void run() {
				while (true) {
					try {
						Thread.sleep(Integer.MAX_VALUE);
					} catch (final InterruptedException ex) {
					}
				}
			}
		};
	}
	
	public void start() {
		if ( thread!=null && thread.isAlive() ) {
			return;
		}
		
		thread = new Thread() {
			@Override
			public void run() {

				long prev = System.nanoTime() / 1000000;
				int framesDrawn = 1; // frames of the current step already drawn (the step itself is frame 0)
				try {
					for (;;) {
						final long cur = System.nanoTime() / 1000000;
						if (cur - prev >= TICK_INTERVAL) {
							// Logic step
							if (cur > prev + TICK_INTERVAL * 2) {
								prev = cur;
							} else {
								prev += TICK_INTERVAL;
							}
							framesDrawn = 1;
							try {
								tick();
							} catch (final RuntimeException e) {
								// For example a shimeji dismissed right now: the others (and the next ones) go on
								log.log(Level.WARNING, "Error in a step of the animation", e);
							}
						} else if (framesDrawn < FRAMES_PER_TICK
								&& cur - prev >= (long) TICK_INTERVAL * framesDrawn / FRAMES_PER_TICK) {
							// In-between frame: windows part way along the step
							framesDrawn++;
							try {
								frame((float) (framesDrawn - 1) / FRAMES_PER_TICK);
							} catch (final RuntimeException e) {
								log.log(Level.WARNING, "Error in a frame of the animation", e);
							}
						}
						// Until the next frame or step (it used to wake up every millisecond: 3% of a core for nothing)
						final long nextFrame = framesDrawn < FRAMES_PER_TICK
								? prev + (long) TICK_INTERVAL * framesDrawn / FRAMES_PER_TICK
								: prev + TICK_INTERVAL;
						final long wait = nextFrame - System.nanoTime() / 1000000;
						Thread.sleep(Math.max(1, Math.min(wait, TICK_INTERVAL)));
					}
				} catch (final InterruptedException e) {
				}
			}
		};
		thread.setDaemon(false);
		
		thread.start();
	}
	
	public void stop() {
		if ( thread==null || !thread.isAlive() ) {
			return;
		}
		thread.interrupt();
		try {
			thread.join();
		} catch (InterruptedException e) {
		}
	}

	/** A frame between two logic steps: only moves the windows part way. */
	private void frame( final float progress )
	{
		synchronized (this.getMascots()) {
			for (final Mascot mascot : this.getMascots()) {
				mascot.frame(progress);
			}
		}
	}

	/** Ticks since the windows were last put back on top. */
	private int onTopTicks = 0;

	private void tick( )
        {
            // Update the first environmental information
            NativeFactory.getInstance().getEnvironment().tick();

		synchronized (this.getMascots()) {

			// Add the mascot if it should be added
			for (final Mascot mascot : this.getAdded()) {
				this.getMascots().add(mascot);
			}
			this.getAdded().clear();

			// Remove the mascot if it should be removed
			for (final Mascot mascot : this.getRemoved()) {
				this.getMascots().remove(mascot);
			}
			this.getRemoved().clear();

			// Advance mascot's time
			for (final Mascot mascot : this.getMascots()) {
				mascot.tick();
			}

			// Once a second, back above the taskbar and other always-on-top windows
			if (++this.onTopTicks >= 25) {
				this.onTopTicks = 0;
				for (final Mascot mascot : this.getMascots()) {
					mascot.keepOnTop();
				}
			}
			
			// Advance mascot's time
			for (final Mascot mascot : this.getMascots()) {
				mascot.apply();
			}
		}

		if (isExitOnLastRemoved()) {
			if (this.getMascots().size() == 0) {
				Main.getInstance().exit();
			}
		}
	}

	public void add(final Mascot mascot) {
		synchronized (this.getAdded()) {
			this.getAdded().add(mascot);
			this.getRemoved().remove(mascot);
		}
		mascot.setManager(this);
	}

	public void remove(final Mascot mascot) {
		synchronized (this.getAdded()) {
			this.getAdded().remove(mascot);
			this.getRemoved().add(mascot);
		}
		mascot.setManager(null);
	}

	public void setBehaviorAll(final String name) {
		synchronized (this.getMascots()) {
			for (final Mascot mascot : this.getMascots()) {
				try {
                                    Configuration configuration = Main.getInstance( ).getConfiguration( mascot.getImageSet( ) );
				    mascot.setBehavior( configuration.buildBehavior( configuration.getSchema( ).getString( name ), mascot ) );
				} catch (final BehaviorInstantiationException e) {
					log.log(Level.SEVERE, "Failed to initialize the following actions", e);
					Main.showError( Main.getInstance( ).getLanguageBundle( ).getString( "FailedSetBehaviourErrorMessage" ), e );
					mascot.dispose();
				} catch (final CantBeAliveException e) {
					log.log(Level.SEVERE, "Fatal Error", e);
                                        Main.showError( Main.getInstance( ).getLanguageBundle( ).getString( "FailedSetBehaviourErrorMessage" ), e );
					mascot.dispose();
				}
			}
		}
	}	
	
	public void setBehaviorAll(final Configuration configuration, final String name, String imageSet) {
		synchronized (this.getMascots()) {
			for (final Mascot mascot : this.getMascots()) {
				try {
					if( mascot.getImageSet().equals(imageSet) ) {
						mascot.setBehavior(configuration.buildBehavior( configuration.getSchema( ).getString( name ), mascot ) );						
					}
				} catch (final BehaviorInstantiationException e) {
					log.log(Level.SEVERE, "Failed to initialize the following actions", e);
					Main.showError( Main.getInstance( ).getLanguageBundle( ).getString( "FailedSetBehaviourErrorMessage" ), e );
					mascot.dispose();
				} catch (final CantBeAliveException e) {
					log.log(Level.SEVERE, "Fatal Error", e);
					Main.showError( Main.getInstance( ).getLanguageBundle( ).getString( "FailedSetBehaviourErrorMessage" ), e );
					mascot.dispose();
				}
			}
		}
	}

	public void remainOne() {
		synchronized (this.getMascots()) {
			int totalMascots = this.getMascots().size();
			for (int i = totalMascots - 1; i > 0; --i) {
				this.getMascots().get(i).dispose();				
			}
		}
        }
        
	public void remainOne( Mascot mascot )
        {
            synchronized( this.getMascots( ) )
            {
                int totalMascots = this.getMascots( ).size( );
                for( int i = totalMascots - 1; i >= 0; --i )
                {
                    if( !this.getMascots( ).get( i ).equals( mascot ) )
                        this.getMascots( ).get( i ).dispose( );
                }
            }
	}
	
	public void remainOne( String imageSet ) {
		synchronized (this.getMascots()) {
			int totalMascots = this.getMascots().size();
			boolean isFirst = true;
			for (int i = totalMascots - 1; i >= 0; --i) {
				Mascot m = this.getMascots().get(i);
				if( m.getImageSet().equals(imageSet) && isFirst) {
					isFirst = false;
				} else if( m.getImageSet().equals(imageSet) && !isFirst) {
					m.dispose();
				}
			}
		}
	}
	
    public void remainNone( String imageSet )
    {
        synchronized( this.getMascots( ) )
        {
            int totalMascots = this.getMascots( ).size( );
            for( int i = totalMascots - 1; i >= 0; --i )
            {
                Mascot m = this.getMascots( ).get( i );
                if( m.getImageSet( ).equals( imageSet ) )
                    m.dispose( );
            }
        }
    }

    public void togglePauseAll( )
    {
        boolean isPaused = true;
        
        synchronized( this.getMascots( ) )
        {
            for( final Mascot mascot : this.getMascots( ) )
            {
                if( !mascot.isPaused( ) )
                {
                    isPaused = false;
                    break;
                }
            }
            
            for( final Mascot mascot : this.getMascots( ) )
            {
                mascot.setPaused( !isPaused );
            }
        }
    }

    public boolean isPaused( )
    {
        boolean isPaused = true;
        
        synchronized( this.getMascots( ) )
        {
            for( final Mascot mascot : this.getMascots( ) )
            {
                if( !mascot.isPaused( ) )
                {
                    isPaused = false;
                    break;
                }
            }
        }
        
        return isPaused;
    }

    public int getCount( )
    {
        return getCount( null );
    }

    /** Whether there is a shimeji (counting ones just created and not counting ones just dismissed). */
    public boolean hasLiving( )
    {
        synchronized( getMascots( ) )
        {
            synchronized( getAdded( ) )
            {
                int count = getMascots( ).size( ) + getAdded( ).size( );
                for( final Mascot mascot : new java.util.ArrayList<>( getRemoved( ) ) )
                {
                    if( getMascots( ).contains( mascot ) || getAdded( ).contains( mascot ) )
                    {
                        count--;
                    }
                }
                return count > 0;
            }
        }
    }

    /** How many shimeji are away because they left the screen. */
    public int getAwayCount( )
    {
        synchronized( getMascots( ) )
        {
            int count = 0;
            for( final Mascot mascot : getMascots( ) )
            {
                if( mascot.isAway( ) )
                {
                    count++;
                }
            }
            return count;
        }
    }

    /**
     * A shimeji that is on the screen and free (not away, not held by the mouse),
     * to deliver a message; the one nearest to the right edge, or null if there is none.
     */
    public Mascot findMessenger( )
    {
        synchronized( getMascots( ) )
        {
            Mascot best = null;
            for( final Mascot mascot : getMascots( ) )
            {
                if( !mascot.isAway( ) && !mascot.isDragging( )
                    && ( best == null || mascot.getAnchor( ).x > best.getAnchor( ).x ) )
                {
                    best = mascot;
                }
            }
            return best;
        }
    }

    /** Any shimeji, also one held by the mouse, off the screen or just created; null if there is none. */
    public Mascot findAny( )
    {
        final java.util.List<Mascot> all = new java.util.ArrayList<>( );
        synchronized( getMascots( ) )
        {
            all.addAll( getMascots( ) );
        }
        synchronized( getAdded( ) )
        {
            all.addAll( getAdded( ) );
        }
        synchronized( getRemoved( ) )
        {
            all.removeAll( getRemoved( ) );
        }
        return all.isEmpty( ) ? null : all.get( 0 );
    }

    /** Brings back now every shimeji that left the screen, instead of waiting. */
    public void callBackAll( )
    {
        synchronized( getMascots( ) )
        {
            for( final Mascot mascot : getMascots( ) )
            {
                mascot.callBack( );
            }
        }
    }
    
    public int getCount( String imageSet )
    {
        synchronized( getMascots( ) )
        {
            if( imageSet == null )
            {
                return getMascots( ).size( );
            }
            else   
            {
                int count = 0;
                for( int index = 0; index < getMascots( ).size( ); index++ )
                {
                    Mascot m = getMascots( ).get( index );
                    if( m.getImageSet( ).equals( imageSet ) )
                        count++;
                }
                return count;
            }
        }
    }

	private List<Mascot> getMascots() {
		return this.mascots;
	}

	private Set<Mascot> getAdded() {
		return this.added;
	}

	private Set<Mascot> getRemoved() {
		return this.removed;
	}
        
        /**
         * Returns a Mascot with the given affordance.
         * @param affordance
         * @return A WeakReference to a mascot with the required affordance, or null
         */
        public WeakReference<Mascot> getMascotWithAffordance( String affordance )
        {
            synchronized( this.getMascots( ) )
            {
                for( final Mascot mascot : this.getMascots( ) )
                {
                    if( mascot.getAffordances( ).contains( affordance ) )
                        return new WeakReference<Mascot>( mascot );
                }
            }
            
            return null;
        }

    public boolean hasOverlappingMascotsAtPoint( Point anchor )
    {
        int count = 0;
        
        synchronized( this.getMascots( ) )
        {
            for( final Mascot mascot : this.getMascots( ) )
            {
                if( mascot.getAnchor( ).equals( anchor ) )
                    count++;
                if( count > 1 )
                    return true;
            }
        }

        return false;
    }

	public void disposeAll() {
		synchronized (this.getMascots()) {
			for (int i = this.getMascots().size() - 1; i >= 0; --i) {
				this.getMascots().get(i).dispose();
			}
		}
	}
}
