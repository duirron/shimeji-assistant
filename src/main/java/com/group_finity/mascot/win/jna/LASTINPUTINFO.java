package com.group_finity.mascot.win.jna;

import com.sun.jna.Structure;

/**
 * When the user last used the mouse or keyboard (GetLastInputInfo).
 */
@Structure.FieldOrder({"cbSize", "dwTime"})
public class LASTINPUTINFO extends Structure {
	public int cbSize = size();
	/** GetTickCount() value of the last input event. */
	public int dwTime;
}
