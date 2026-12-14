package com.group_finity.mascot.win.jna;

import com.sun.jna.Native;
import com.sun.jna.win32.StdCallLibrary;

/**
 * The few Kernel32 functions Shimeji-ee needs.
 */
public interface Kernel32 extends StdCallLibrary {

	Kernel32 INSTANCE = Native.load("Kernel32", Kernel32.class);

	/** Milliseconds since Windows started (wraps around every 49.7 days). */
	int GetTickCount();
}
