package com.group_finity.mascot.assistant;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.BorderFactory;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The window with another computer's screen, seen and controlled from this Aizen: mouse, wheel,
 * keyboard, clipboard, monitors, full screen and files. It speaks the same messages as the
 * panel's page (tela.js in the hub); the other side is {@link RemoteHost}.
 */
final class RemoteViewer extends JFrame
{
    private static final long serialVersionUID = 1L;
    private static final Logger log = Logger.getLogger( RemoteViewer.class.getName( ) );

    private static final HttpClient HTTP = HttpClient.newBuilder( ).connectTimeout( Duration.ofSeconds( 10 ) ).build( );
    private static final Map<String, RemoteViewer> OPEN = new ConcurrentHashMap<>( );
    private static final int MAX_FRAME = 16 * 1024 * 1024;

    /** CSS cursors (what the other side sends) -> the ones here. */
    private static final Map<String, Integer> CURSORS = Map.ofEntries(
            Map.entry( "text", Cursor.TEXT_CURSOR ), Map.entry( "wait", Cursor.WAIT_CURSOR ), Map.entry( "progress", Cursor.WAIT_CURSOR ),
            Map.entry( "crosshair", Cursor.CROSSHAIR_CURSOR ), Map.entry( "pointer", Cursor.HAND_CURSOR ),
            Map.entry( "nwse-resize", Cursor.NW_RESIZE_CURSOR ), Map.entry( "nesw-resize", Cursor.NE_RESIZE_CURSOR ),
            Map.entry( "ew-resize", Cursor.E_RESIZE_CURSOR ), Map.entry( "ns-resize", Cursor.N_RESIZE_CURSOR ), Map.entry( "move", Cursor.MOVE_CURSOR ) );

    private record Choice( String label, String value )
    {
        @Override
        public String toString( )
        {
            return label;
        }
    }

    private final String computer;
    /** Asks the server for a new access: an address with a ticket, or why not. */
    private final transient Supplier<String> newPage;
    /** Everything leaves through here, one at a time and in order. */
    private final transient ExecutorService sender = worker( "Shimeji remote viewer sender" );
    private final transient ExecutorService painter = worker( "Shimeji remote viewer painter" );
    private final transient RemoteKeyboard keyboard = new RemoteKeyboard( this::key );

    private final RemotePicture picture = new RemotePicture( this );
    private final JScrollPane scroll = new JScrollPane( picture );
    private final JPanel bar = new JPanel( new BorderLayout( ) );
    private final javax.swing.JMenu monitors = new javax.swing.JMenu( "Monitor" );
    private final JLabel signal = new JLabel( " " );
    private final JToggleButton control = new JToggleButton( "Controlando", true );
    private final javax.swing.JCheckBoxMenuItem fit = new javax.swing.JCheckBoxMenuItem( "Ajustar à janela", true );
    private final JToggleButton full = new JToggleButton( "Tela cheia" );
    private final JButton filesButton = new JButton( "Arquivos" );
    // Asked here, done there: what comes back is what is shown
    private final javax.swing.JCheckBoxMenuItem dark = new javax.swing.JCheckBoxMenuItem( "Tela preta lá" );
    private final javax.swing.JCheckBoxMenuItem block = new javax.swing.JCheckBoxMenuItem( "Bloquear o mouse e o teclado de lá" );
    private final javax.swing.JCheckBoxMenuItem lockOnExit = new javax.swing.JCheckBoxMenuItem( "Travar quando eu sair" );
    private final List<JMenuItem> needControl = new ArrayList<>( );
    private final Timer ping = new Timer( 1000, e -> sendPing( ) );
    private transient RemoteFilePanel filePanel;
    /** What the person there lets this side do. */
    private volatile boolean mayControl = true;
    private volatile long answerMillis = -1;
    private volatile int frames;
    private volatile long bytes;
    private volatile String stats = "";
    private Rectangle before;
    private boolean rebuilding;
    private String remoteCursor = "default";

    private transient volatile WebSocket socket;
    private volatile String address = "";
    private volatile String ticket = "";
    private volatile boolean closed;
    /** It is over: no connecting again by itself. */
    private volatile boolean ended;
    private volatile int retries;
    private volatile long lastHeard;
    /** The server says something every 20 seconds. */
    private static final long SILENCE_NANOS = TimeUnit.SECONDS.toNanos( 70 );
    /** The number of this clipboard when both sides had the same, or when the last thing was copied there. */
    private volatile int shared = -1;
    private volatile long pastingUntil = System.nanoTime( );
    private volatile int pastingSequence;
    private volatile boolean wholeScreen;
    private volatile boolean controlling = true;

    static boolean isAnyOpen( )
    {
        return !OPEN.isEmpty( );
    }

    /** Opens the window, or brings the one already open. Any thread. */
    static void open( final String computer, final Supplier<String> newPage, final E2E e2e )
    {
        SwingUtilities.invokeLater( ( ) ->
        {
            final RemoteViewer already = OPEN.get( computer );
            if( already != null )
            {
                already.setExtendedState( already.getExtendedState( ) & ~ICONIFIED );
                already.toFront( );
                if( already.ended )
                {
                    already.startOver( );
                }
                return;
            }
            final RemoteViewer viewer = new RemoteViewer( computer, newPage, e2e );
            OPEN.put( computer, viewer );
            viewer.setVisible( true );
            viewer.startOver( );
        } );
    }

    private static ExecutorService worker( final String name )
    {
        return Executors.newSingleThreadExecutor( task ->
        {
            final Thread thread = new Thread( task, name );
            thread.setDaemon( true );
            return thread;
        } );
    }

    /** This computer's identity: binds the session to both computers. */
    private final transient E2E e2e;
    /** The key of this connection, made here when it opens; agreed when the other computer answers with its own. */
    private transient E2E.Session offered;
    private volatile transient E2E.Session crypto;

    private RemoteViewer( final String computer, final Supplier<String> newPage, final E2E e2e )
    {
        super( "Tela de " + computer );
        this.computer = computer;
        this.e2e = e2e;
        this.newPage = newPage;
        setDefaultCloseOperation( DISPOSE_ON_CLOSE );

        buildBar( );
        scroll.setBorder( null );
        scroll.getViewport( ).setBackground( Color.BLACK );
        scroll.getVerticalScrollBar( ).setUnitIncrement( 40 );
        scroll.getHorizontalScrollBar( ).setUnitIncrement( 40 );
        FileTransfer.acceptDrops( picture, this::sendFiles );
        add( bar, BorderLayout.NORTH );
        add( scroll, BorderLayout.CENTER );

        final Rectangle desk = getGraphicsConfiguration( ).getBounds( );
        setSize( (int)( desk.width * 0.8 ), (int)( desk.height * 0.82 ) );
        setMinimumSize( new Dimension( 640, 400 ) );
        setLocationRelativeTo( null );

        addWindowListener( new WindowAdapter( )
        {
            @Override
            public void windowClosed( final WindowEvent e )
            {
                shutDown( );
            }
        } );
        picture.addFocusListener( new FocusListener( )
        {
            @Override
            public void focusGained( final FocusEvent e )
            {
                keyboard.listen( controlling );
            }

            @Override
            public void focusLost( final FocusEvent e )
            {
                letGo( );
            }
        } );
        keyboard.start( );
        ping.start( );
    }

    private void shutDown( )
    {
        // Leaving on purpose: there the black screen and the block end at once, and it locks if asked
        try
        {
            sender.submit( ( ) -> transmit( message( "sair" ) ) ).get( 2, TimeUnit.SECONDS );
        }
        catch( final Exception e )
        {
            log.log( Level.FINE, "Leaving not said", e );
        }
        if( filePanel != null )
        {
            filePanel.dispose( );
        }
        closed = true;
        ping.stop( );
        picture.stop( );
        keyboard.stop( );
        OPEN.remove( computer, this );
        final WebSocket current = socket;
        socket = null;
        if( current != null )
        {
            current.abort( ); // the server tells the other side, which lets go of every key
        }
        sender.shutdownNow( );
        painter.shutdownNow( );
    }

    // ---------------------------------------------------------------- toolbar

    private void buildBar( )
    {
        // As the page's floating bar: how it is going, then Tela, Teclado, Arquivos, Ações, and control
        signal.setIcon( new Dot( ) );
        signal.setText( computer );
        signal.setFont( signal.getFont( ).deriveFont( java.awt.Font.BOLD ) );
        signal.setBorder( BorderFactory.createEmptyBorder( 0, 10, 0, 14 ) );
        signal.setToolTipText( "Como está a conexão" );

        final JPanel middle = new JPanel( new FlowLayout( FlowLayout.CENTER, 4, 4 ) );
        middle.add( menuButton( "Tela ▾", "Monitores, tamanho e qualidade", screenMenu( ) ) );
        middle.add( menuButton( "Teclado ▾", "Atalhos para mandar lá", keysMenu( ) ) );
        filesButton.setToolTipText( "Arquivos deste computador e de lá, lado a lado" );
        filesButton.addActionListener( e -> files( ) );
        middle.add( filesButton );
        middle.add( menuButton( "Ações ▾", "Área de transferência, privacidade e travar", actionsMenu( ) ) );

        control.setToolTipText( "Desligue para só olhar, sem mexer por engano" );
        control.addActionListener( e -> setControl( control.isSelected( ) ) );
        middle.add( control );

        full.setToolTipText( "Em tela cheia, a tecla Windows e o Alt+Tab também vão para lá. Para sair, leve o mouse ao topo da tela" );
        full.addActionListener( e -> showFull( full.isSelected( ) ) );
        middle.add( full );

        final JButton leave = new JButton( "Sair" );
        leave.setToolTipText( "Sair do acesso" );
        leave.setForeground( new Color( 0xC0392B ) );
        leave.addActionListener( e -> dispose( ) );
        middle.add( leave );

        bar.add( signal, BorderLayout.WEST );
        bar.add( middle, BorderLayout.CENTER );
        bar.setBorder( BorderFactory.createMatteBorder( 0, 0, 1, 0, new Color( 0xD8D2DE ) ) );
    }

    /** The coloured dot of how the connection is going. */
    private final class Dot implements javax.swing.Icon
    {
        @Override
        public void paintIcon( final java.awt.Component where, final java.awt.Graphics g, final int x, final int y )
        {
            final java.awt.Graphics2D pen = (java.awt.Graphics2D)g.create( );
            pen.setRenderingHint( java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON );
            final long ms = answerMillis;
            pen.setColor( ms < 0 ? Color.GRAY : ms < 120 ? new Color( 0x2EAD6B ) : ms < 300 ? new Color( 0xE0A030 ) : new Color( 0xE0534A ) );
            pen.fillOval( x, y + 2, 10, 10 );
            pen.dispose( );
        }

        @Override
        public int getIconWidth( )
        {
            return 14;
        }

        @Override
        public int getIconHeight( )
        {
            return 14;
        }
    }

    private void showStats( )
    {
        final long ms = answerMillis;
        final String word = ms < 0 ? "Sem conexão" : ms < 120 ? "Conexão boa" : ms < 300 ? "Conexão média" : "Conexão fraca";
        signal.setToolTipText( word + ( ms < 0 ? "" : ": " + stats ) );
        signal.repaint( );
    }

    private JButton menuButton( final String label, final String tip, final JPopupMenu menu )
    {
        final JButton button = new JButton( label );
        button.setToolTipText( tip );
        button.addActionListener( e -> menu.show( button, 0, button.getHeight( ) ) );
        return button;
    }

    private JPopupMenu screenMenu( )
    {
        final JPopupMenu menu = new JPopupMenu( );
        monitors.setEnabled( false );
        monitors.setToolTipText( "Quando lá tem mais de um monitor" );
        menu.add( monitors );
        fit.setToolTipText( "Ajusta a imagem à janela, ou mostra no tamanho real" );
        fit.addActionListener( e ->
        {
            picture.revalidate( );
            picture.repaint( );
            picture.requestFocusInWindow( );
        } );
        menu.add( fit );
        menu.addSeparator( );
        final javax.swing.ButtonGroup qualities = new javax.swing.ButtonGroup( );
        for( final Choice choice : new Choice[ ] { new Choice( "Qualidade automática", "auto" ), new Choice( "Mais nítida", "nitido" ), new Choice( "Mais rápida", "rapido" ) } )
        {
            final javax.swing.JRadioButtonMenuItem item = new javax.swing.JRadioButtonMenuItem( choice.label( ), choice.value( ).equals( "auto" ) );
            item.addActionListener( e ->
            {
                send( message( "qualidade", "s", choice.value( ) ) );
                picture.requestFocusInWindow( );
            } );
            qualities.add( item );
            menu.add( item );
        }
        menu.addSeparator( );
        item( menu, "Atualizar a imagem", ( ) -> send( message( "tudo" ) ) );
        item( menu, "Salvar um print", this::savePrint );
        return menu;
    }

    private JPopupMenu keysMenu( )
    {
        final JPopupMenu menu = new JPopupMenu( );
        keys( menu, "Gerenciador de Tarefas", "ControlLeft", "ShiftLeft", "Escape" );
        keys( menu, "Tecla Windows", "MetaLeft" );
        keys( menu, "Alt + Tab", "AltLeft", "Tab" );
        keys( menu, "Alt + F4", "AltLeft", "F4" );
        keys( menu, "Mostrar a área de trabalho", "MetaLeft", "KeyD" );
        keys( menu, "Explorador de Arquivos", "MetaLeft", "KeyE" );
        keys( menu, "Executar (Win + R)", "MetaLeft", "KeyR" );
        keys( menu, "Esc", "Escape" );
        return menu;
    }

    private JPopupMenu actionsMenu( )
    {
        final JPopupMenu menu = new JPopupMenu( );
        needControl.add( item( menu, "Colar daqui para lá", ( ) -> paste( true ) ) );
        needControl.add( item( menu, "Copiar de lá para cá", ( ) -> send( message( "copia" ) ) ) );
        menu.addSeparator( );
        dark.setToolTipText( "A tela de lá fica preta para quem está na frente dela; você continua vendo tudo" );
        block.setToolTipText( "Quem está lá não mexe no mouse e no teclado enquanto você usa. Lá, Esc três vezes libera" );
        lockOnExit.setToolTipText( "Quando você sair ou a conexão cair de vez, o computador de lá trava" );
        for( final Object[ ] one : new Object[ ][ ] { { dark, "preta" }, { block, "bloqueio" }, { lockOnExit, "travarsair" } } )
        {
            final javax.swing.JCheckBoxMenuItem item = (javax.swing.JCheckBoxMenuItem)one[ 0 ];
            final String type = (String)one[ 1 ];
            item.addActionListener( e ->
            {
                final boolean wanted = item.isSelected( );
                item.setSelected( !wanted ); // until the other side says it is done
                final JsonObject message = message( type );
                message.addProperty( "on", wanted );
                send( message );
                picture.requestFocusInWindow( );
            } );
            needControl.add( item );
            menu.add( item );
        }
        menu.addSeparator( );
        final JMenuItem lock = item( menu, "Travar o computador agora", ( ) ->
        {
            if( JOptionPane.showConfirmDialog( this, "Travar " + computer + "? Para destravar, alguém precisa digitar a senha do Windows lá: daqui não dá.",
                                               getTitle( ), JOptionPane.OK_CANCEL_OPTION ) == JOptionPane.OK_OPTION )
            {
                send( message( "travar" ) );
            }
        } );
        lock.setForeground( new Color( 0xC0392B ) );
        needControl.add( lock );
        return menu;
    }

    private void setControl( final boolean on )
    {
        controlling = on && mayControl;
        control.setSelected( controlling );
        control.setText( controlling ? "Controlando" : "Só vendo" );
        if( !controlling )
        {
            letGo( );
        }
        showCursor( );
        picture.requestFocusInWindow( );
        keyboard.listen( controlling && picture.isFocusOwner( ) );
    }

    /** What the person there lets this side do. */
    private void permitted( final JsonObject message )
    {
        final boolean before = mayControl;
        mayControl = message.get( "controle" ).getAsBoolean( );
        control.setEnabled( mayControl );
        control.setToolTipText( mayControl ? "Desligue para só olhar, sem mexer por engano" : "Quem está lá só deixou ver" );
        needControl.forEach( item -> item.setEnabled( mayControl ) );
        if( !mayControl && controlling )
        {
            setControl( false );
        }
        else if( mayControl && !before )
        {
            setControl( true );
        }
        if( before && !mayControl )
        {
            picture.notice( "Quem está lá só deixou ver.", false );
            new Timer( 3000, e ->
            {
                ( (Timer)e.getSource( ) ).stop( );
                picture.notice( "", false );
            } ).start( );
        }
        final boolean files = message.get( "arquivos" ).getAsBoolean( );
        filesButton.setEnabled( files );
        filesButton.setToolTipText( files ? "Arquivos deste computador e de lá, lado a lado" : "Quem está lá não deixou mexer nos arquivos" );
        if( !files && filePanel != null )
        {
            filePanel.setVisible( false );
        }
    }

    private void files( )
    {
        if( filePanel == null )
        {
            filePanel = new RemoteFilePanel( this, computer, this::send );
        }
        filePanel.showPanel( );
    }

    /** What is on the screen now, as a PNG in the folder Aizen of Downloads. */
    private void savePrint( )
    {
        final BufferedImage shot = picture.copy( );
        if( shot == null )
        {
            return;
        }
        final String name = computer.replaceAll( "[\\\\/:*?\"<>|]", "_" ) + " "
                + java.time.LocalDateTime.now( ).format( java.time.format.DateTimeFormatter.ofPattern( "yyyy-MM-dd HH-mm-ss" ) ) + ".png";
        CompletableFuture.runAsync( ( ) ->
        {
            try
            {
                final Path folder = Path.of( System.getProperty( "user.home" ), "Downloads", "Aizen" );
                Files.createDirectories( folder );
                ImageIO.write( shot, "png", folder.resolve( name ).toFile( ) );
                Assistant.say( "Print salvo", "Em Downloads\\Aizen: " + name );
            }
            catch( final IOException e )
            {
                Assistant.say( "Não consegui salvar o print", e.getMessage( ) );
            }
        } );
    }

    private void keys( final JPopupMenu menu, final String label, final String... names )
    {
        needControl.add( item( menu, label, ( ) -> sendKeys( names ) ) );
    }

    private void sendKeys( final String... names )
    {
        final JsonObject message = message( "c" );
        final JsonArray list = new JsonArray( );
        for( final String name : names )
        {
            list.add( name );
        }
        message.add( "k", list );
        send( message );
    }

    private JMenuItem item( final JPopupMenu menu, final String label, final Runnable action )
    {
        final JMenuItem item = new JMenuItem( label );
        item.addActionListener( e ->
        {
            action.run( );
            picture.requestFocusInWindow( );
        } );
        menu.add( item );
        return item;
    }

    /** Full screen: the bar hides, and comes back with the mouse at the top. */
    private void showFull( final boolean on )
    {
        final Rectangle monitor = getGraphicsConfiguration( ).getBounds( );
        if( on )
        {
            before = getBounds( );
        }
        // The window without its frame has to be made again, without being taken as closed
        rebuilding = true;
        dispose( );
        SwingUtilities.invokeLater( ( ) -> rebuilding = false );
        wholeScreen = on;
        setUndecorated( on );
        bar.setVisible( !on );
        setBounds( on ? monitor : before );
        setVisible( true );
        picture.requestFocusInWindow( );
    }

    @Override
    protected void processWindowEvent( final WindowEvent e )
    {
        if( e.getID( ) != WindowEvent.WINDOW_CLOSED || !rebuilding )
        {
            super.processWindowEvent( e );
        }
    }

    /** @param y how far the mouse is from the top of the window */
    void mouseAt( final int y )
    {
        if( wholeScreen && y <= 1 && !bar.isVisible( ) )
        {
            bar.setVisible( true );
        }
        else if( wholeScreen && bar.isVisible( ) && y > bar.getHeight( ) + 30 )
        {
            bar.setVisible( false );
        }
    }

    private void showMonitors( final JsonObject message )
    {
        final JsonArray list = message.getAsJsonArray( "lista" );
        final int current = message.get( "atual" ).getAsInt( );
        monitors.removeAll( );
        final javax.swing.ButtonGroup group = new javax.swing.ButtonGroup( );
        for( int i = 0; i < list.size( ); i++ )
        {
            final int index = i;
            final JsonObject one = list.get( i ).getAsJsonObject( );
            final javax.swing.JRadioButtonMenuItem button = new javax.swing.JRadioButtonMenuItem(
                    "Monitor " + ( i + 1 ) + " (" + one.get( "w" ).getAsInt( ) + " × " + one.get( "h" ).getAsInt( ) + ")"
                    + ( one.get( "p" ).getAsBoolean( ) ? ", principal" : "" ), i == current );
            button.addActionListener( e ->
            {
                final JsonObject change = message( "monitor" );
                change.addProperty( "i", index );
                send( change );
                picture.requestFocusInWindow( );
            } );
            group.add( button );
            monitors.add( button );
        }
        monitors.setEnabled( list.size( ) > 1 );
    }

    private void showCursor( )
    {
        picture.setCursor( Cursor.getPredefinedCursor( controlling ? CURSORS.getOrDefault( remoteCursor, Cursor.DEFAULT_CURSOR ) : Cursor.DEFAULT_CURSOR ) );
    }

    boolean isFitting( )
    {
        return fit.isSelected( );
    }

    boolean isControlling( )
    {
        return controlling;
    }

    JScrollPane scroll( )
    {
        return scroll;
    }

    private void sendFiles( final List<File> files )
    {
        Assistant.sendFiles( computer, files, text -> Assistant.say( text, null, "enviar-arquivo" ) );
    }

    // ---------------------------------------------------------------- connection

    /** A new access, asked to the server. */
    void startOver( )
    {
        ended = false;
        pastingUntil = System.nanoTime( );
        retries = 0;
        picture.notice( "Chamando " + computer + "...", false );
        CompletableFuture.supplyAsync( newPage ).thenAccept( page ->
        {
            final int hash = page.indexOf( "/tela#" );
            if( hash < 0 )
            {
                ended = true;
                picture.notice( page, true );
                return;
            }
            address = page.substring( 0, hash );
            ticket = page.substring( hash + "/tela#".length( ) );
            connect( );
        } ).exceptionally( e ->
        {
            log.log( Level.WARNING, "No access to the remote screen", e );
            ended = true;
            picture.notice( "Não consegui falar com o servidor.", true );
            return null;
        } );
    }

    private void connect( )
    {
        if( closed )
        {
            return;
        }
        final WebSocket old = socket;
        socket = null;
        if( old != null )
        {
            old.abort( );
        }
        // The page's own address, as a browser says it: without the path the address may have
        final URI server = URI.create( address );
        HTTP.newWebSocketBuilder( ).connectTimeout( Duration.ofSeconds( 10 ) ).header( "User-Agent", ServerLink.AGENT ).header( "Origin", server.getScheme( ) + "://" + server.getAuthority( ) )
            .buildAsync( URI.create( address.replaceFirst( "^http", "ws" ) + "/ws/ver" ), new Listener( ) )
            .exceptionally( e ->
            {
                log.log( Level.INFO, "Remote screen not connected: {0}", e.toString( ) );
                lost( null );
                return null;
            } );
    }

    /** The connection fell: again, with the ticket kept for that, a few times. */
    private synchronized void lost( final WebSocket which )
    {
        if( closed || ended || which != socket )
        {
            return;
        }
        socket = null;
        keyboard.forget( );
        answerMillis = -1;
        showStats( );
        pastingUntil = System.nanoTime( ); // the answer of a paste will not come any more
        if( ++retries > 5 )
        {
            ended = true;
            picture.notice( "Sem conexão com o servidor.", true );
            return;
        }
        picture.notice( "A conexão caiu. Conectando de novo...", false );
        CompletableFuture.delayedExecutor( 800L * retries, TimeUnit.MILLISECONDS ).execute( this::connect );
    }

    private final class Listener implements WebSocket.Listener
    {
        private final StringBuilder text = new StringBuilder( );
        private final ByteArrayOutputStream frame = new ByteArrayOutputStream( );

        @Override
        public void onOpen( final WebSocket from )
        {
            if( closed )
            {
                from.abort( );
                return;
            }
            lastHeard = System.nanoTime( );
            socket = from;
            final JsonObject hello = new JsonObject( );
            hello.addProperty( "bilhete", ticket );
            // Straight to this connection, before anything else that may be waiting to leave
            from.sendText( hello.toString( ), true ).join( );
            // A key only for this connection: the other computer answers with its own, and then all goes sealed
            crypto = null;
            offered = new E2E.Session( );
            final JsonObject key = new JsonObject( );
            key.addProperty( "t", "chave" );
            key.addProperty( "e", offered.publicKey( ) );
            from.sendText( key.toString( ), true ).join( );
            from.request( 1 );
        }

        @Override
        public CompletionStage<?> onPing( final WebSocket from, final ByteBuffer message )
        {
            lastHeard = System.nanoTime( ); // answered by Java itself
            from.request( 1 );
            return null;
        }

        @Override
        public CompletionStage<?> onText( final WebSocket from, final CharSequence data, final boolean last )
        {
            text.append( data );
            if( last )
            {
                final String message = text.toString( );
                text.setLength( 0 );
                if( agreed( from, message ) )
                {
                    from.request( 1 );
                    return null;
                }
                SwingUtilities.invokeLater( ( ) ->
                {
                    if( from == socket )
                    {
                        received( message );
                    }
                } );
            }
            from.request( 1 );
            return null;
        }

        @Override
        public CompletionStage<?> onBinary( final WebSocket from, final ByteBuffer data, final boolean last )
        {
            final byte[ ] part = new byte[ data.remaining( ) ];
            data.get( part );
            if( frame.size( ) + part.length > MAX_FRAME )
            {
                from.abort( );
                lost( from );
                return null;
            }
            frame.write( part, 0, part.length );
            bytes += part.length;
            if( last )
            {
                final byte[ ] opened;
                try
                {
                    final E2E.Session key = crypto;
                    if( key == null )
                    {
                        throw new java.security.GeneralSecurityException( "Sealed before the key" );
                    }
                    opened = key.open( frame.toByteArray( ) );
                }
                catch( final java.security.GeneralSecurityException e )
                {
                    log.log( Level.WARNING, "Remote screen: a message did not open", e );
                    frame.reset( );
                    from.abort( );
                    SwingUtilities.invokeLater( ( ) -> picture.notice( "A conexão não confere com a chave de " + computer + ". Por segurança, fechei.", true ) );
                    return null;
                }
                frame.reset( );
                if( opened.length > 0 && opened[ 0 ] == 0 )
                {
                    final String message = new String( opened, 1, opened.length - 1, java.nio.charset.StandardCharsets.UTF_8 );
                    SwingUtilities.invokeLater( ( ) ->
                    {
                        if( from == socket )
                        {
                            received( message );
                        }
                    } );
                    from.request( 1 );
                    return null;
                }
                final ByteBuffer whole = ByteBuffer.wrap( opened, 1, opened.length - 1 ).slice( );
                try
                {
                    painter.execute( ( ) -> paint( whole ) );
                }
                catch( final RejectedExecutionException e )
                {
                    return null; // closing
                }
            }
            from.request( 1 );
            return null;
        }

        @Override
        public CompletionStage<?> onClose( final WebSocket from, final int status, final String reason )
        {
            // After what was said before closing, which may be that it is over
            SwingUtilities.invokeLater( ( ) -> lost( from ) );
            return null;
        }

        @Override
        public void onError( final WebSocket from, final Throwable error )
        {
            log.log( Level.INFO, "Remote screen connection: {0}", error.toString( ) );
            SwingUtilities.invokeLater( ( ) -> lost( from ) );
        }
    }

    /** The other computer's key for this connection: from now on all is sealed. @return whether it was that */
    private boolean agreed( final WebSocket from, final String text )
    {
        if( !text.contains( "\"chave\"" ) )
        {
            return false;
        }
        try
        {
            final JsonObject message = JsonParser.parseString( text ).getAsJsonObject( );
            if( !"chave".equals( message.get( "t" ).getAsString( ) ) || offered == null )
            {
                return false;
            }
            // Between two Aizens, both identities go into the key: nobody in the middle can stand for the other
            offered.agree( message.get( "e" ).getAsString( ), false, e2e != null && e2e.known( computer ) != null ? e2e.between( computer ) : null );
            crypto = offered;
            offered = null;
        }
        catch( final java.security.GeneralSecurityException | RuntimeException e )
        {
            log.log( Level.WARNING, "Remote screen: bad key from the other computer", e );
            from.abort( );
        }
        return true;
    }

    private void received( final String text )
    {
        try
        {
            final JsonObject message = JsonParser.parseString( text ).getAsJsonObject( );
            final JsonElement words = message.get( "s" );
            switch( message.get( "t" ).getAsString( ) )
            {
                case "sessao" -> ticket = message.get( "retomar" ).getAsString( );
                case "monitores" -> showMonitors( message );
                case "cursor" ->
                {
                    remoteCursor = words.getAsString( );
                    showCursor( );
                }
                case "pos" ->
                {
                    // the mouse there: here it is already seen in the picture's place
                }
                case "pong" ->
                {
                    answerMillis = Math.round( System.nanoTime( ) / 1e6 - message.get( "q" ).getAsDouble( ) );
                    showStats( );
                }
                case "permissoes" -> permitted( message );
                case "protecao" ->
                {
                    dark.setSelected( message.get( "preta" ).getAsBoolean( ) );
                    block.setSelected( message.get( "bloqueio" ).getAsBoolean( ) );
                    lockOnExit.setSelected( message.get( "travarsair" ).getAsBoolean( ) );
                }
                case "pasta" ->
                {
                    if( filePanel != null )
                    {
                        filePanel.folder( message );
                    }
                }
                case "baixou" ->
                {
                    if( filePanel != null )
                    {
                        filePanel.brought( message );
                    }
                }
                case "recebeu" ->
                {
                    if( filePanel != null )
                    {
                        filePanel.received( message );
                    }
                }
                case "clip" -> copied( message );
                case "colou" -> pasted( message );
                case "recado" -> Assistant.say( words.getAsString( ), null );
                case "aviso" -> picture.notice( words.getAsString( ), false );
                case "caiu" ->
                {
                    ended = true;
                    pastingUntil = System.nanoTime( );
                    picture.notice( words.getAsString( ), true );
                }
                case "erro" ->
                {
                    ended = message.has( "fim" ) && message.get( "fim" ).getAsBoolean( );
                    pastingUntil = System.nanoTime( );
                    picture.notice( words.getAsString( ), true );
                }
                default -> log.log( Level.FINE, "Unknown remote message: {0}", message.get( "t" ) );
            }
        }
        catch( final RuntimeException e )
        {
            log.log( Level.FINE, "Bad remote message", e );
        }
    }

    private void paint( final ByteBuffer frame )
    {
        final int number = frame.remaining( ) < 4 ? 0 : frame.getInt( );
        try
        {
            picture.draw( frame );
            frames++;
            retries = 0;
        }
        catch( final RuntimeException e )
        {
            log.log( Level.FINE, "Frame not shown", e );
            send( message( "tudo" ) );
        }
        final JsonObject answer = message( "ok" ); // the other side sends the next ones at the pace they are shown
        answer.addProperty( "n", number );
        send( answer );
    }

    // ---------------------------------------------------------------- keyboard and clipboard

    private void letGo( )
    {
        keyboard.listen( false );
        keyboard.forget( );
        send( message( "solta" ) );
    }

    /**
     * A key of this keyboard. Runs in the hook's thread, which Windows waits for.
     *
     * @return true if it went to the other computer, and nothing here should see it
     */
    private boolean key( final String name, final boolean down, final RemoteKeyboard.Held held )
    {
        if( !wholeScreen && ( name.startsWith( "Meta" ) || ( down && held.alt( ) && ( name.equals( "Tab" ) || name.equals( "Escape" ) ) ) ) )
        {
            return false; // in a window, Alt+Tab and the Windows key are of this computer
        }
        if( down && name.equals( "KeyV" ) && held.control( ) && !held.alt( ) && !held.shift( ) && !held.windows( ) )
        {
            paste( false );
            return true;
        }
        final JsonObject message = message( "k", "c", name );
        message.addProperty( "d", down );
        send( message );
        if( down && held.control( ) && !held.alt( ) && ( name.equals( "KeyC" ) || name.equals( "KeyX" ) ) )
        {
            send( message( "copiou" ) );
            shared = SharedClipboard.sequence( ); // the last thing copied is there
        }
        return wholeScreen || !name.startsWith( "Alt" ); // Alt is also needed here, for Alt+Tab
    }

    /**
     * Ctrl+V there: what was copied last, here or there, is what gets pasted. Text and pictures
     * go at once; files go by the server and are pasted when they are all there.
     */
    private void paste( final boolean fromMenu )
    {
        inOrder( ( ) ->
        {
            final int sequence = SharedClipboard.sequence( );
            // The menu says "from here to there", so it always sends
            final SharedClipboard.Content copied = sequence == shared && !fromMenu ? SharedClipboard.Content.NOTHING : SharedClipboard.read( );
            if( copied.files( ) != null )
            {
                pasteFiles( copied.files( ), sequence );
                return;
            }
            if( copied.picture( ) != null )
            {
                transmit( message( "colaimg", "s", copied.picture( ) ) );
            }
            else
            {
                final JsonObject message = message( "cola", "s", copied.text( ) == null ? "" : copied.text( ) );
                if( fromMenu )
                {
                    message.addProperty( "tecla", true );
                }
                transmit( message );
            }
            shared = sequence;
        } );
    }

    private void pasteFiles( final List<File> files, final int sequence )
    {
        final long now = System.nanoTime( );
        if( now - pastingUntil < 0 )
        {
            picture.notice( "Ainda estou colando os arquivos de antes.", false );
            return; // Ctrl+V again while they go
        }
        pastingUntil = now + TimeUnit.MINUTES.toNanos( 30 );
        pastingSequence = sequence;
        Assistant.sendCopied( computer, files, ( ids, error ) ->
        {
            if( error != null )
            {
                pastingUntil = System.nanoTime( );
                Assistant.say( error, null );
                return;
            }
            final JsonObject message = message( "colaarq" );
            final JsonArray list = new JsonArray( );
            ids.forEach( list::add );
            message.add( "ids", list );
            // After a long wait the user may be doing something else there: then they press Ctrl+V
            message.addProperty( "tecla", System.nanoTime( ) - now < TimeUnit.SECONDS.toNanos( 15 ) );
            send( message );
        } );
    }

    /** The other side has the files (or not). */
    private void pasted( final JsonObject message )
    {
        pastingUntil = System.nanoTime( );
        if( message.has( "erro" ) )
        {
            Assistant.say( message.get( "erro" ).getAsString( ), null );
            return;
        }
        shared = pastingSequence;
        if( !message.get( "colado" ).getAsBoolean( ) )
        {
            Assistant.say( "Os arquivos chegaram em " + computer + ": é só colar lá com Ctrl+V.", null, "copiar-colar" );
        }
    }

    /** Something was copied there. */
    private void copied( final JsonObject message )
    {
        if( message.has( "arquivos" ) )
        {
            filesCopied( message.getAsJsonArray( "arquivos" ) );
        }
        else if( message.has( "img" ) )
        {
            final String picture = message.get( "img" ).getAsString( );
            inOrder( ( ) -> keep( ( ) -> SharedClipboard.putPicture( picture ) ) );
        }
        else
        {
            final String text = message.get( "s" ).getAsString( );
            inOrder( ( ) -> keep( ( ) -> SharedClipboard.putText( text ) ) );
        }
    }

    private void filesCopied( final JsonArray list )
    {
        final int before = SharedClipboard.sequence( );
        shared = before; // the last thing copied is there
        final List<CompletableFuture<Path>> coming = new ArrayList<>( );
        for( final JsonElement file : list )
        {
            coming.add( FileTransfer.arrival( file.getAsJsonObject( ).get( "id" ).getAsString( ) ).copy( ) );
        }
        CompletableFuture.allOf( coming.toArray( CompletableFuture[ ]::new ) ).orTimeout( 30, TimeUnit.MINUTES ).whenComplete( ( nothing, error ) ->
        {
            if( error != null )
            {
                Assistant.say( error.getCause( ) instanceof IOException ? error.getCause( ).getMessage( ) : "Os arquivos copiados lá não chegaram aqui.", null );
            }
            else if( SharedClipboard.sequence( ) == before ) // nothing else was copied here meanwhile
            {
                final List<File> files = coming.stream( ).map( one -> one.join( ).toFile( ) ).toList( );
                keep( ( ) -> SharedClipboard.putFiles( files ) );
                Assistant.say( files.size( ) == 1 ? "\"" + files.get( 0 ).getName( ) + "\" já está aqui: é só colar com Ctrl+V."
                                                  : files.size( ) + " arquivos já estão aqui: é só colar com Ctrl+V.", null );
            }
        } );
    }

    /** Puts in this clipboard what the other side already has. */
    private void keep( final BooleanSupplier put )
    {
        if( put.getAsBoolean( ) )
        {
            shared = SharedClipboard.sequence( );
        }
    }

    /** Before a right click there: "Colar" in its menu pastes the text that was copied here last. */
    void beforeMenu( )
    {
        inOrder( ( ) ->
        {
            final int sequence = SharedClipboard.sequence( );
            final String text = sequence == shared ? null : SharedClipboard.read( ).text( );
            if( text != null )
            {
                transmit( message( "area", "s", text ) );
                shared = sequence;
            }
        } );
    }

    // ---------------------------------------------------------------- what leaves

    static JsonObject message( final String type )
    {
        final JsonObject message = new JsonObject( );
        message.addProperty( "t", type );
        return message;
    }

    private static JsonObject message( final String type, final String name, final String value )
    {
        final JsonObject message = message( type );
        message.addProperty( name, value );
        return message;
    }

    private void sendPing( )
    {
        final long rate = bytes;
        final int shown = frames;
        bytes = 0;
        frames = 0;
        stats = answerMillis + " ms, " + shown + " quadros/s, " + ( rate < 1_000_000 ? rate / 1000 + " kB/s" : String.format( "%.1f MB/s", rate / 1e6 ) );
        showStats( );
        final WebSocket current = socket;
        if( current != null && System.nanoTime( ) - lastHeard > SILENCE_NANOS )
        {
            current.abort( ); // it died without a word
            lost( current );
            return;
        }
        final JsonObject message = message( "ping" );
        message.addProperty( "q", System.nanoTime( ) / 1e6 );
        send( message );
    }

    void send( final JsonObject message )
    {
        inOrder( ( ) -> transmit( message ) );
    }

    private void inOrder( final Runnable task )
    {
        try
        {
            sender.execute( task );
        }
        catch( final RejectedExecutionException e )
        {
            log.log( Level.FINE, "Closing, not sent" );
        }
    }

    private void transmit( final JsonObject message )
    {
        final WebSocket current = socket;
        if( current == null )
        {
            return;
        }
        final E2E.Session key = crypto;
        if( key == null )
        {
            return; // before the key: nobody would read it on the other side
        }
        try
        {
            current.sendBinary( ByteBuffer.wrap( key.seal( 0, message.toString( ).getBytes( java.nio.charset.StandardCharsets.UTF_8 ) ) ), true ).join( );
        }
        catch( final java.security.GeneralSecurityException e )
        {
            log.log( Level.WARNING, "Remote screen: could not seal", e );
        }
        catch( final RuntimeException e )
        {
            lost( current );
        }
    }
}
