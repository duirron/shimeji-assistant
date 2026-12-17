package com.group_finity.mascot.mac;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.util.ArrayList;
import java.util.HashSet;
import java.lang.management.ManagementFactory;

import com.sun.jna.Pointer;
import com.sun.jna.Memory;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.LongByReference;
import com.sun.jna.ptr.PointerByReference;

import com.group_finity.mascot.environment.Area;
import com.group_finity.mascot.environment.Environment;
import com.group_finity.mascot.mac.jna.Carbon;
import com.group_finity.mascot.mac.jna.ProcessSerialNumber;
import com.group_finity.mascot.mac.jna.AXValueRef;
import com.group_finity.mascot.mac.jna.AXUIElementRef;
import com.group_finity.mascot.mac.jna.CFTypeRef;
import com.group_finity.mascot.mac.jna.CGPoint;
import com.group_finity.mascot.mac.jna.CGSize;
import com.group_finity.mascot.mac.jna.CFStringRef;
import com.group_finity.mascot.mac.jna.CFNumberRef;
import com.group_finity.mascot.mac.jna.CFArrayRef;

/**
 * Gets, with the Accessibility API, information about the desktop that is hard to get in Java.
 */
class MacEnvironment extends Environment {

  /**
		On the Mac the active window can be found,
		so the shimeji reacts to it.

		So in this class activeIE has another name: frontmostWindow
   */
	private static Area activeIE = new Area();
  private static Area frontmostWindow = activeIE;

	private static final int screenWidth =
		(int) Math.round(Toolkit.getDefaultToolkit().getScreenSize().getWidth());
	private static final int screenHeight =
		(int) Math.round(Toolkit.getDefaultToolkit().getScreenSize().getHeight());

	private static Carbon carbon = Carbon.INSTANCE;

	// On the Mac, ManagementFactory.getRuntimeMXBean().getName() gives
	// the text PID@machine-name
	private static long myPID =
		Long.parseLong(ManagementFactory.getRuntimeMXBean().getName().split("@")[0]);

	private static long currentPID = myPID;

	private static HashSet<Long> touchedProcesses = new HashSet<Long>();

	static final CFStringRef
  	kAXPosition = createCFString("AXPosition"),
		kAXSize = createCFString("AXSize"),
		kAXFocusedWindow = createCFString("AXFocusedWindow"),
		kDock = createCFString("com.apple.Dock"),
		kTileSize = createCFString("tilesize"),
		kOrientation = createCFString("orientation"),
		kAXChildren = createCFString("AXChildren");

  private static Rectangle getFrontmostAppRect() {
		Rectangle ret;
		long pid = getCurrentPID();

		AXUIElementRef application =
			carbon.AXUIElementCreateApplication(pid);

		PointerByReference windowp = new PointerByReference();

		// XXX: are errors to be checked in other places too?
		if (carbon.AXUIElementCopyAttributeValue(
					application, kAXFocusedWindow, windowp) == carbon.kAXErrorSuccess) {
			AXUIElementRef window = new AXUIElementRef();
			window.setPointer(windowp.getValue());
			ret = getRectOfWindow(window);
		} else {
			ret = null;
		}

		carbon.CFRelease(application);
		return ret;
  }

	private static long getFrontmostAppsPID() {
		ProcessSerialNumber frontProcessPsn = new ProcessSerialNumber();
		LongByReference frontProcessPidp = new LongByReference();

		carbon.GetFrontProcess(frontProcessPsn);
		carbon.GetProcessPID(frontProcessPsn, frontProcessPidp);

		return frontProcessPidp.getValue();
	}

	private static CGPoint getPositionOfWindow(AXUIElementRef window) {
		CGPoint position = new CGPoint();
		AXValueRef axvalue = new AXValueRef();
		PointerByReference valuep = new PointerByReference();

		carbon.AXUIElementCopyAttributeValue(window, kAXPosition, valuep);
		axvalue.setPointer(valuep.getValue());
		carbon.AXValueGetValue(axvalue, carbon.kAXValueCGPointType, position.getPointer());
		position.read();

		return position;
	}

	private static CGSize getSizeOfWindow(AXUIElementRef window) {
		CGSize size = new CGSize();
		AXValueRef axvalue = new AXValueRef();
		PointerByReference valuep = new PointerByReference();

		carbon.AXUIElementCopyAttributeValue(window, kAXSize, valuep);
		axvalue.setPointer(valuep.getValue());
		carbon.AXValueGetValue(axvalue, carbon.kAXValueCGSizeType, size.getPointer());
		size.read();

		return size;
	}

	private static void moveFrontmostWindow(final Point point) {
		AXUIElementRef application =
			carbon.AXUIElementCreateApplication(currentPID);

		PointerByReference windowp = new PointerByReference();

		if (carbon.AXUIElementCopyAttributeValue(
					application, kAXFocusedWindow, windowp) == carbon.kAXErrorSuccess) {
			AXUIElementRef window = new AXUIElementRef();
			window.setPointer(windowp.getValue());
			moveWindow(window, (int) point.x, (int) point.y);
		}

		carbon.CFRelease(application);
	}

	private static void restoreWindowsNotIn(final Rectangle rect) {
		Rectangle visibleArea = getWindowVisibleArea();
		for (long pid : getTouchedProcesses()) {
			AXUIElementRef application =
				carbon.AXUIElementCreateApplication(pid);

			for (AXUIElementRef window : getWindowsOf(application)) {
				carbon.CFRetain(window);
				Rectangle windowRect = getRectOfWindow(window);
				if (!visibleArea.intersects(windowRect)) {
					moveWindow(window, 0, 0);
				}
				carbon.CFRelease(window);
			}

			carbon.CFRelease(application);
		}
	}

	private static ArrayList<AXUIElementRef> getWindowsOf(AXUIElementRef application) {
		PointerByReference axWindowsp = new PointerByReference();
		ArrayList<AXUIElementRef> ret = new ArrayList<AXUIElementRef>();

		carbon.AXUIElementCopyAttributeValue(application, kAXChildren, axWindowsp);

		if (axWindowsp.getValue() == Pointer.NULL) {
			return ret;
		}

		CFArrayRef cfWindows = new CFArrayRef();
		cfWindows.setPointer(axWindowsp.getValue());

		for (long i = 0, l = carbon.CFArrayGetCount(cfWindows); i < l; ++i) {
			Pointer p = carbon.CFArrayGetValueAtIndex(cfWindows, i);
			AXUIElementRef el = new AXUIElementRef();
			el.setPointer(p);
			ret.add(el);
		}

		return ret;
	}

	private static Rectangle getRectOfWindow(AXUIElementRef window) {
		CGPoint pos = getPositionOfWindow(window);
		CGSize size = getSizeOfWindow(window);
		return new Rectangle(pos.getX(), pos.getY(), size.getWidth(), size.getHeight());
	}

	private static void moveWindow(AXUIElementRef window, int x, int y) {
		CGPoint position = new CGPoint((double) x, (double) y);
		position.write();
		AXValueRef axvalue = carbon.AXValueCreate(
			carbon.kAXValueCGPointType, position.getPointer());
		carbon.AXUIElementSetAttributeValue(window, kAXPosition, axvalue);
	}

	private static CFStringRef createCFString(String s) {
		return carbon.CFStringCreateWithCharacters(null, s.toCharArray(), s.length());
	}

	private static int getScreenWidth() {
		return screenWidth;
	}

	private static int getScreenHeight() {
		return screenHeight;
	}

	/**
		 When min < max:
		 returns x if min <= x <= max
		 returns min if x < min
		 returns max if x > max
	 */
	private static double betweenOrLimit(double x, double min, double max) {
		return Math.min(Math.max(x, min), max);
	}

	/**
		Returns the area where a window can be moved without being pushed back.
		On the Mac, a window moved all the way out of the screen
		is pushed back into the screen.
	 */
	private static Rectangle getWindowVisibleArea() {
		final int menuBarHeight = 22;
		int x = 1, y = menuBarHeight,
			width = getScreenWidth() - 2, // it starts at 0
			height = getScreenHeight() - menuBarHeight;

		refreshDockState();
		final String orientation = getDockOrientation();
		final int tilesize = getDockTileSize();

		if ("bottom".equals(orientation)) {
			height -= tilesize;
		} else if ("right".equals(orientation)) {
			width -= tilesize;
		}	else if ("left".equals(orientation)) {
			x += tilesize;
			width -= tilesize;
		}	else /* if ("null".equals(orientation)) */ {
			// the side of the Dock is not known, so any side works
			x += tilesize;
			width -= 2 * tilesize;
		}

		Rectangle r = new Rectangle(x, y, width, height);
		return r;
	}

	private static String getDockOrientation() {
		CFTypeRef orientationRef =
			carbon.CFPreferencesCopyValue(
				kOrientation, kDock, carbon.kCurrentUser, carbon.kAnyHost);

		// CFPreferencesCopyValue gives null on some machines
		if (orientationRef == null) {
			return "null";
		}

		final int bufsize = 64;
		Memory buf = new Memory(64);
		carbon.CFStringGetCString(
			orientationRef, buf, bufsize, carbon.CFStringGetSystemEncoding());
		carbon.CFRelease(orientationRef);
		String ret = buf.getString(0);
		buf.clear();
		return ret;
	}

	private static int getDockTileSize() {
		/**
			 There is no cheap way to follow the height of the Dock,
			 so for now this returns a number larger than the largest Dock.

			 The value from CFPreferencesCopyValue
			 is not the one from AppleScript,
			 and the one from AppleScript is right.

			 With the pid and the Accessibility API the value is right,
			 but "killall Dock" then crashes it (SEGV).
			 Not to crash, the pid must be found again every time,
			 and the only way is to go through the list of processes.
			 This is called too often for AppleScript.
			 This trade-off is left for later.
		 */
		return 100;
	}

	private static void refreshDockState() {
		carbon.CFPreferencesAppSynchronize(kDock);
	}

	private static long getCurrentPID() {
		return currentPID;
	}

	private static void setCurrentPID(long newPID) {
		if (newPID != myPID) {
			currentPID = newPID;
			getTouchedProcesses().add(newPID);
		}
	}

	private static HashSet<Long> getTouchedProcesses() {
		return touchedProcesses;
	}

  private void updateFrontmostWindow() {
    final Rectangle
			frontmostWindowRect = getFrontmostAppRect(),
			windowVisibleArea = getWindowVisibleArea();

    frontmostWindow.setVisible(
      (frontmostWindowRect != null)
      && frontmostWindowRect.intersects(windowVisibleArea)
			&& !frontmostWindowRect.contains(windowVisibleArea) // not the desktop
			);
    frontmostWindow.set(
      frontmostWindowRect == null ? new Rectangle(-1, -1, 0, 0) : frontmostWindowRect);
  }

	private static void updateFrontmostApp() {
		long newPID = getFrontmostAppsPID();
		setCurrentPID(newPID);
	}

	@Override
	public void tick() {
		super.tick();
		this.updateFrontmostApp();
    this.updateFrontmostWindow();
	}

	@Override
	public void moveActiveIE(final Point point) {
		/**
			As said above, a window moved all the way out of the screen is pushed back,
			so in that case it is moved as far as it can go.
		 */
		final Rectangle
			visibleRect = getWindowVisibleArea(),
			windowRect  = getFrontmostAppRect();

		final double
			minX = visibleRect.getMinX() - windowRect.getWidth(), // where it stops on the left
			maxX = visibleRect.getMaxX(),													// where it stops on the right
			minY = visibleRect.getMinY(),													// where it stops at the top
																														// (it cannot go
																														//  above the menu bar)
			maxY = visibleRect.getMaxY();													// where it stops at the bottom

		double
			pX   = point.getX(),
			pY   = point.getY();

		// stop on X
		pX = betweenOrLimit(pX, minX, maxX);

		// stop on Y
		pY = betweenOrLimit(pY, minY, maxY);

		point.setLocation(pX, pY);
		moveFrontmostWindow(point);
	}
        
    @Override
    public void minimizeActiveIE( )
    {
    };

	@Override
	public void restoreIE() {
		final Rectangle visibleRect = getWindowVisibleArea();
		restoreWindowsNotIn(visibleRect);
		getTouchedProcesses().clear();
	}

	@Override
	public Area getWorkArea() {
		return getScreen();
	}

	@Override
	public Area getActiveIE() {
		return this.activeIE;
	}
        
    @Override
    public String getActiveIETitle( )
    {
        return null;
    }

    @Override
    public void refreshCache()
    {
    }

    @Override
    public void dispose( )
    {
    }
}
