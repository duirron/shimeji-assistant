package com.group_finity.mascot.assistant;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import com.sun.jna.Memory;
import com.sun.jna.Platform;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HBITMAP;
import com.sun.jna.platform.win32.WinDef.HDC;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.RECT;
import com.sun.jna.platform.win32.WinDef.DWORD;
import com.sun.jna.platform.win32.WinDef.WORD;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;

/**
 * The computer whose Claude Code (in VS Code) is seen and answered from another computer:
 * a small "AnyDesk" that only reaches the VS Code window. It is off until switched on here
 * (Assistente > "Deixar ver o Claude daqui", claude.remoto=true), and every action happens
 * only inside the VS Code window.
 */
final class ClaudeRemote
{
    private static final Logger log = Logger.getLogger( ClaudeRemote.class.getName( ) );

    private static final int PW_RENDERFULLCONTENT = 2;
    private static final int MAX_WIDTH = 1280;

    private static final int MOUSEEVENTF_LEFTDOWN = 0x0002;
    private static final int MOUSEEVENTF_LEFTUP = 0x0004;
    private static final int MOUSEEVENTF_RIGHTDOWN = 0x0008;
    private static final int MOUSEEVENTF_RIGHTUP = 0x0010;
    private static final int MOUSEEVENTF_WHEEL = 0x0800;

    private ClaudeRemote( )
    {
    }

    static boolean isSupported( )
    {
        return Platform.isWindows( );
    }

    // ---------------------------------------------------------------- the VS Code window

    /** The biggest visible VS Code window, or null. */
    static HWND findVsCode( )
    {
        final AtomicReference<HWND> best = new AtomicReference<>( );
        final long[ ] bestArea = { 0 };
        User32.INSTANCE.EnumWindows( ( hwnd, data ) ->
        {
            if( !User32.INSTANCE.IsWindowVisible( hwnd ) )
            {
                return true;
            }
            final IntByReference pid = new IntByReference( );
            User32.INSTANCE.GetWindowThreadProcessId( hwnd, pid );
            final boolean code = ProcessHandle.of( pid.getValue( ) ).flatMap( p -> p.info( ).command( ) )
                    .map( c -> c.toLowerCase( Locale.ROOT ).endsWith( "\\code.exe" ) ).orElse( false );
            if( !code || User32.INSTANCE.GetWindowTextLength( hwnd ) == 0 )
            {
                return true;
            }
            final RECT rect = new RECT( );
            User32.INSTANCE.GetWindowRect( hwnd, rect );
            final long area = (long)( rect.right - rect.left ) * ( rect.bottom - rect.top );
            if( area > bestArea[ 0 ] )
            {
                bestArea[ 0 ] = area;
                best.set( hwnd );
            }
            return true;
        }, null );
        return best.get( );
    }

    /** A JPEG of the VS Code window, Base64, prefixed with "img:"; or a sentence saying why not. */
    static String screenshot( )
    {
        final HWND window = findVsCode( );
        if( window == null )
        {
            return "O VS Code não está aberto neste computador.";
        }
        if( com.group_finity.mascot.win.jna.User32.INSTANCE.IsIconic( window.getPointer( ) ) != 0 )
        {
            // Opened again only when nobody is using this computer: whoever is here can keep it minimized
            if( com.group_finity.mascot.lock.LockService.idleMillis( ) < 60_000 )
            {
                return "O VS Code está minimizado, e tem alguém usando este computador.";
            }
            User32.INSTANCE.ShowWindow( window, WinUser.SW_RESTORE );
        }
        final BufferedImage image = capture( window );
        if( image == null )
        {
            return "Não consegui ver a janela do VS Code (a tela está travada?).";
        }
        try
        {
            return "img:" + Base64.getEncoder( ).encodeToString( jpeg( scaled( image ) ) );
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "Could not encode the VS Code picture", e );
            return "Não consegui preparar a imagem.";
        }
    }

    /** PrintWindow with PW_RENDERFULLCONTENT: works for VS Code (Chromium) even behind other windows. */
    private static BufferedImage capture( final HWND window )
    {
        final RECT rect = new RECT( );
        User32.INSTANCE.GetWindowRect( window, rect );
        final int width = rect.right - rect.left;
        final int height = rect.bottom - rect.top;
        if( width <= 0 || height <= 0 )
        {
            return null;
        }
        final HDC screen = User32.INSTANCE.GetDC( null );
        final HDC memory = GDI32.INSTANCE.CreateCompatibleDC( screen );
        final HBITMAP bitmap = GDI32.INSTANCE.CreateCompatibleBitmap( screen, width, height );
        final HANDLE old = GDI32.INSTANCE.SelectObject( memory, bitmap );
        try
        {
            if( !User32.INSTANCE.PrintWindow( window, memory, PW_RENDERFULLCONTENT ) )
            {
                return null;
            }
            final WinGDI.BITMAPINFO info = new WinGDI.BITMAPINFO( );
            info.bmiHeader.biWidth = width;
            info.bmiHeader.biHeight = -height; // top-down
            info.bmiHeader.biPlanes = 1;
            info.bmiHeader.biBitCount = 32;
            info.bmiHeader.biCompression = WinGDI.BI_RGB;
            final Memory pixels = new Memory( (long)width * height * 4 );
            GDI32.INSTANCE.SelectObject( memory, old );
            if( GDI32.INSTANCE.GetDIBits( memory, bitmap, 0, height, pixels, info, WinGDI.DIB_RGB_COLORS ) == 0 )
            {
                return null;
            }
            final BufferedImage image = new BufferedImage( width, height, BufferedImage.TYPE_INT_RGB );
            image.setRGB( 0, 0, width, height, pixels.getIntArray( 0, width * height ), 0, width );
            return image;
        }
        finally
        {
            GDI32.INSTANCE.SelectObject( memory, old ); // a selected bitmap cannot be deleted
            GDI32.INSTANCE.DeleteObject( bitmap );
            GDI32.INSTANCE.DeleteDC( memory );
            User32.INSTANCE.ReleaseDC( null, screen );
        }
    }

    private static BufferedImage scaled( final BufferedImage image )
    {
        if( image.getWidth( ) <= MAX_WIDTH )
        {
            return image;
        }
        final int height = image.getHeight( ) * MAX_WIDTH / image.getWidth( );
        final BufferedImage small = new BufferedImage( MAX_WIDTH, height, BufferedImage.TYPE_INT_RGB );
        final Graphics2D g = small.createGraphics( );
        g.setRenderingHint( RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR );
        g.drawImage( image, 0, 0, MAX_WIDTH, height, null );
        g.dispose( );
        return small;
    }

    private static byte[ ] jpeg( final BufferedImage image ) throws IOException
    {
        final ImageWriter writer = ImageIO.getImageWritersByFormatName( "jpg" ).next( );
        final ImageWriteParam param = writer.getDefaultWriteParam( );
        param.setCompressionMode( ImageWriteParam.MODE_EXPLICIT );
        param.setCompressionQuality( 0.7f );
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream( );
        try( MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream( bytes ) )
        {
            writer.setOutput( out );
            writer.write( null, new IIOImage( image, null, null ), param );
        }
        finally
        {
            writer.dispose( );
        }
        return bytes.toByteArray( );
    }

    // ---------------------------------------------------------------- acting in it

    /** Brings VS Code to the front; false if it is not there (nothing is typed elsewhere). */
    private static HWND front( )
    {
        final HWND window = findVsCode( );
        if( window == null )
        {
            return null;
        }
        if( com.group_finity.mascot.win.jna.User32.INSTANCE.IsIconic( window.getPointer( ) ) != 0 )
        {
            User32.INSTANCE.ShowWindow( window, WinUser.SW_RESTORE );
        }
        if( window.equals( User32.INSTANCE.GetForegroundWindow( ) ) )
        {
            return window;
        }
        // Windows lets the program that made the last input bring a window to the front: a key that
        // means nothing (0xE8). Not ALT: in VS Code it moves the focus to the menu, and typing fails
        com.group_finity.mascot.win.jna.User32.INSTANCE.keybd_event( (byte)0xE8, (byte)0, 0, null );
        com.group_finity.mascot.win.jna.User32.INSTANCE.keybd_event( (byte)0xE8, (byte)0, 2, null );
        User32.INSTANCE.SetForegroundWindow( window );
        sleep( 120 );
        return window.equals( User32.INSTANCE.GetForegroundWindow( ) ) ? window : null;
    }

    /**
     * A click at a place of the VS Code window, given as fractions of its width and height
     * ("0.52,0.91" or "0.52,0.91,direito"; "rolar,-3" scrolls).
     */
    static String click( final String where )
    {
        final HWND window = front( );
        if( window == null )
        {
            return "Não consegui trazer o VS Code para a frente.";
        }
        try
        {
            final String[ ] parts = where.split( "," );
            final RECT rect = new RECT( );
            User32.INSTANCE.GetWindowRect( window, rect );
            if( parts[ 0 ].equals( "rolar" ) )
            {
                mouse( MOUSEEVENTF_WHEEL, Integer.parseInt( parts[ 1 ].strip( ) ) * 120 );
                return "ok";
            }
            final double fx = Math.max( 0, Math.min( 1, Double.parseDouble( parts[ 0 ] ) ) );
            final double fy = Math.max( 0, Math.min( 1, Double.parseDouble( parts[ 1 ] ) ) );
            final int x = rect.left + (int)Math.round( fx * ( rect.right - rect.left - 1 ) );
            final int y = rect.top + (int)Math.round( fy * ( rect.bottom - rect.top - 1 ) );
            com.group_finity.mascot.win.jna.User32.INSTANCE.SetCursorPos( x, y );
            sleep( 40 );
            final boolean right = parts.length > 2 && parts[ 2 ].strip( ).startsWith( "dir" );
            mouse( right ? MOUSEEVENTF_RIGHTDOWN : MOUSEEVENTF_LEFTDOWN, 0 );
            mouse( right ? MOUSEEVENTF_RIGHTUP : MOUSEEVENTF_LEFTUP, 0 );
            return "ok";
        }
        catch( final RuntimeException e )
        {
            return "Clique inválido.";
        }
    }

    /** Types text into VS Code (the place that has the cursor), as Unicode characters. */
    static String type( final String text )
    {
        if( text == null || text.isEmpty( ) )
        {
            return "ok";
        }
        if( front( ) == null )
        {
            return "Não consegui trazer o VS Code para a frente.";
        }
        for( final char c : text.toCharArray( ) )
        {
            unicodeKey( c );
        }
        return "ok";
    }

    /** A key: enter, esc, tab, apagar, cima, baixo, esquerda, direita, ctrl+c... */
    static String key( final String name )
    {
        final int vk = switch( name == null ? "" : name.toLowerCase( Locale.ROOT ) )
        {
            case "enter" -> 0x0D;
            case "esc" -> 0x1B;
            case "tab" -> 0x09;
            case "apagar" -> 0x08;
            case "cima" -> 0x26;
            case "baixo" -> 0x28;
            case "esquerda" -> 0x25;
            case "direita" -> 0x27;
            case "ctrl+c" -> -0x43;
            default -> 0;
        };
        if( vk == 0 )
        {
            return "Tecla desconhecida.";
        }
        if( front( ) == null )
        {
            return "Não consegui trazer o VS Code para a frente.";
        }
        final com.group_finity.mascot.win.jna.User32 keys = com.group_finity.mascot.win.jna.User32.INSTANCE;
        if( vk < 0 )
        {
            keys.keybd_event( (byte)0x11, (byte)0, 0, null );
            keys.keybd_event( (byte)-vk, (byte)0, 0, null );
            keys.keybd_event( (byte)-vk, (byte)0, 2, null );
            keys.keybd_event( (byte)0x11, (byte)0, 2, null );
        }
        else
        {
            keys.keybd_event( (byte)vk, (byte)0, 0, null );
            keys.keybd_event( (byte)vk, (byte)0, 2, null );
        }
        return "ok";
    }

    private static void unicodeKey( final char c )
    {
        final WinUser.INPUT[ ] inputs = (WinUser.INPUT[ ])new WinUser.INPUT( ).toArray( 2 );
        for( int i = 0; i < 2; i++ )
        {
            inputs[ i ].type = new DWORD( WinUser.INPUT.INPUT_KEYBOARD );
            inputs[ i ].input.setType( "ki" );
            inputs[ i ].input.ki.wVk = new WORD( 0 );
            inputs[ i ].input.ki.wScan = new WORD( c );
            inputs[ i ].input.ki.dwFlags = new DWORD( 0x0004 | ( i == 1 ? 0x0002 : 0 ) ); // UNICODE, KEYUP
        }
        User32.INSTANCE.SendInput( new DWORD( 2 ), inputs, inputs[ 0 ].size( ) );
    }

    private static void mouse( final int flags, final int data )
    {
        final WinUser.INPUT input = new WinUser.INPUT( );
        input.type = new DWORD( WinUser.INPUT.INPUT_MOUSE );
        input.input.setType( "mi" );
        input.input.mi.dwFlags = new DWORD( flags );
        input.input.mi.mouseData = new DWORD( data );
        User32.INSTANCE.SendInput( new DWORD( 1 ), new WinUser.INPUT[ ] { input }, input.size( ) );
    }

    private static void sleep( final long millis )
    {
        try
        {
            Thread.sleep( millis );
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
        }
    }
}
