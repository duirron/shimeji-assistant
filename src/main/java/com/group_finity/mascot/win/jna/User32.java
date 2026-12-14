package com.group_finity.mascot.win.jna;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;

/**
 * Original Author: Yuki Yamada of Group Finity (http://www.group-finity.com/Shimeji/)
 * Currently developed by Shimeji-ee Group.
 */

public interface User32 extends StdCallLibrary{

	User32 INSTANCE = Native.load("User32", User32.class);

	int SM_CXSCREEN = 0;
	int SM_CYSCREEN = 1;

	int GetSystemMetrics(int nIndex);

	int SPI_GETWORKAREA = 48;

	int SystemParametersInfoW(int uiAction, int uiParam, RECT pvParam, int fWinIni);

	Pointer GetForegroundWindow();

	int GetWindowThreadProcessId(Pointer hWnd, IntByReference lpdwProcessId);

	int SW_RESTORE = 9;

	boolean SetForegroundWindow(Pointer hWnd);

	/** When the user last moved the mouse or pressed a key. */
	boolean GetLastInputInfo(LASTINPUTINFO plii);

	/** Keeps the mouse cursor inside the rectangle; null lets it go. */
	boolean ClipCursor(RECT lpRect);

	boolean SetCursorPos(int X, int Y);

	int VK_MENU = 0x12;
	int KEYEVENTF_KEYUP = 0x0002;

	void keybd_event(byte bVk, byte bScan, int dwFlags, Pointer dwExtraInfo);

	int GW_HWNDFIRST = 0;
	int GW_HWNDNEXT = 2;

	Pointer GetWindow(Pointer hWnd, int uCmd );

	int IsWindow(Pointer hWnd);
	int IsWindowVisible(Pointer hWnd);

	int GWL_STYLE = -16;
	int GWL_EXSTYLE = -20;

	int GetWindowLongW(Pointer hWnd, int nIndex);
	int SetWindowLongW(Pointer hWnd, int nIndex, int dwNewLong);

	int WS_MAXIMIZE = 0x01000000;
	int WS_EX_LAYERED = 0x00080000;

	int IsIconic(Pointer hWnd);
	int IsZoomed(Pointer hWnd);

	int GetWindowTextW(Pointer hWnd, char[] lpString, int nMaxCount);
	int GetClassNameW(Pointer hWnd, char[] lpString, int nMaxCount);

	int GetWindowRect(Pointer hWnd, RECT lpRect);

	int ERROR = 0;

	int GetWindowRgn(Pointer hWnd, Pointer hRgn);
        
        int ShowWindow( Pointer hWnd, int uCmd );

	int MoveWindow(Pointer hWnd, int X, int Y, int nWidth, int nHeight, int bRepaint);

	int BringWindowToTop(Pointer hWnd);

	Pointer HWND_TOPMOST = Pointer.createConstant( -1 );
	int SWP_NOSIZE = 0x0001;
	int SWP_NOMOVE = 0x0002;
	int SWP_NOACTIVATE = 0x0010;
	int SWP_NOOWNERZORDER = 0x0200;
	int SWP_ASYNCWINDOWPOS = 0x4000;

	int SetWindowPos( Pointer hWnd, Pointer hWndInsertAfter, int X, int Y, int cx, int cy, int uFlags );

	Pointer GetDC(Pointer hWnd);
	int ReleaseDC(Pointer hWnd, Pointer hDC);

	int ULW_ALPHA = 2;

	int UpdateLayeredWindow(Pointer hWnd, Pointer hdcDst,
			POINT pptDst, SIZE psize,
			Pointer hdcSrc, POINT pptSrc, int crKey,
			BLENDFUNCTION pblend, int dwFlags );

    interface WNDENUMPROC extends StdCallCallback {
        /** Return whether to continue enumeration. */
        boolean callback(Pointer hWnd, Pointer arg);
    }

    boolean EnumWindows(WNDENUMPROC lpEnumFunc, Pointer arg);

    int SetProcessDPIAware( );
    
    //boolean GetMonitorInfoA( ) // TODO look into for future patches
}
