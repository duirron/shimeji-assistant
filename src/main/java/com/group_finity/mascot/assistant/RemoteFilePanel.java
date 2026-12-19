package com.group_finity.mascot.assistant;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileSystemView;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Files of both computers side by side, as in RustDesk: this one on the left, the other on the
 * right; "Mandar" puts the chosen files in the folder open there, "Trazer" in the one open here.
 * They go by the server sealed, as the copied and pasted ones.
 */
final class RemoteFilePanel extends JDialog
{
    private static final long serialVersionUID = 1L;
    private static final FileSystemView SYSTEM = FileSystemView.getFileSystemView( );

    private final String computer;
    private final transient Consumer<JsonObject> send;

    private final DefaultListModel<File> localItems = new DefaultListModel<>( );
    private final JList<File> localList = new JList<>( localItems );
    private final JLabel localPlace = new JLabel( );
    private File localFolder;

    private final DefaultListModel<JsonObject> remoteItems = new DefaultListModel<>( );
    private final JList<JsonObject> remoteList = new JList<>( remoteItems );
    private final JLabel remotePlace = new JLabel( "Início" );
    private String remoteFolder = "";
    private String remoteAbove = "";

    private final JButton sendButton = new JButton( "Mandar →" );
    private final JButton bringButton = new JButton( "← Trazer" );
    private final JLabel state = new JLabel( " " );
    private int asked;

    RemoteFilePanel( final RemoteViewer owner, final String computer, final Consumer<JsonObject> send )
    {
        super( owner, "Arquivos: este computador e " + computer, false );
        this.computer = computer;
        this.send = send;
        setDefaultCloseOperation( HIDE_ON_CLOSE );

        final JPanel sides = new JPanel( new GridBagLayout( ) );
        final GridBagConstraints at = new GridBagConstraints( );
        at.fill = GridBagConstraints.BOTH;
        at.weighty = 1;
        at.weightx = 1;
        sides.add( side( "Este computador", localPlace, localList, this::localUp, this::localHome ), at );
        at.weightx = 0;
        at.fill = GridBagConstraints.NONE;
        at.insets = new Insets( 0, 8, 0, 8 );
        final JPanel middle = new JPanel( new GridLayout( 2, 1, 0, 10 ) );
        middle.add( sendButton );
        middle.add( bringButton );
        sides.add( middle, at );
        at.weightx = 1;
        at.fill = GridBagConstraints.BOTH;
        at.insets = new Insets( 0, 0, 0, 0 );
        sides.add( side( computer, remotePlace, remoteList, ( ) -> openRemote( remoteAbove ), ( ) -> openRemote( "" ) ), at );
        sides.setBorder( BorderFactory.createEmptyBorder( 10, 10, 6, 10 ) );

        state.setBorder( BorderFactory.createEmptyBorder( 0, 12, 10, 12 ) );
        add( sides, BorderLayout.CENTER );
        add( state, BorderLayout.SOUTH );

        localList.setCellRenderer( new DefaultListCellRenderer( )
        {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent( final JList<?> list, final Object value, final int index, final boolean selected, final boolean focus )
            {
                final File file = (File)value;
                super.getListCellRendererComponent( list, SYSTEM.getSystemDisplayName( file ).isEmpty( ) ? file.getPath( ) : SYSTEM.getSystemDisplayName( file ),
                                                    index, selected, focus );
                setIcon( SYSTEM.getSystemIcon( file ) );
                return this;
            }
        } );
        remoteList.setCellRenderer( new DefaultListCellRenderer( )
        {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent( final JList<?> list, final Object value, final int index, final boolean selected, final boolean focus )
            {
                final JsonObject item = (JsonObject)value;
                final boolean folder = item.get( "d" ).getAsBoolean( );
                super.getListCellRendererComponent( list, item.get( "n" ).getAsString( ) + ( folder ? "" : "   (" + RemoteFilePanel.size( item.get( "s" ).getAsLong( ) ) + ")" ),
                                                    index, selected, focus );
                setIcon( javax.swing.UIManager.getIcon( folder ? "FileView.directoryIcon" : "FileView.fileIcon" ) );
                return this;
            }
        } );
        for( final JList<?> list : List.of( localList, remoteList ) )
        {
            list.setSelectionMode( ListSelectionModel.MULTIPLE_INTERVAL_SELECTION );
            list.addListSelectionListener( e -> updateButtons( ) );
        }
        opener( localList, ( ) ->
        {
            final File chosen = localList.getSelectedValue( );
            if( chosen != null && chosen.isDirectory( ) )
            {
                openLocal( chosen );
            }
            else if( chosen != null )
            {
                sendFiles( );
            }
        } );
        opener( remoteList, ( ) ->
        {
            final JsonObject chosen = remoteList.getSelectedValue( );
            if( chosen != null && chosen.get( "d" ).getAsBoolean( ) )
            {
                openRemote( chosen.get( "c" ).getAsString( ) );
            }
            else if( chosen != null )
            {
                bring( );
            }
        } );
        FileTransfer.acceptDrops( remoteList, files ->
        {
            localList.clearSelection( );
            sendFiles( files );
        } );
        sendButton.setToolTipText( "Põe os arquivos escolhidos aqui na pasta aberta lá" );
        bringButton.setToolTipText( "Traz os arquivos escolhidos lá para a pasta aberta aqui" );
        sendButton.addActionListener( e -> sendFiles( ) );
        bringButton.addActionListener( e -> bring( ) );

        openLocal( Path.of( System.getProperty( "user.home" ), "Downloads" ).toFile( ) );
        updateButtons( );
        setSize( 900, 560 );
        setMinimumSize( new Dimension( 640, 360 ) );
        setLocationRelativeTo( owner );
    }

    /** Shows the panel, asking the other side for its folder the first time. */
    void showPanel( )
    {
        if( remoteItems.isEmpty( ) )
        {
            openRemote( remoteFolder );
        }
        setVisible( true );
        toFront( );
    }

    private static JPanel side( final String title, final JLabel place, final JList<?> list, final Runnable up, final Runnable home )
    {
        final JPanel side = new JPanel( new BorderLayout( 0, 4 ) );
        final JPanel top = new JPanel( new BorderLayout( 4, 0 ) );
        final JLabel name = new JLabel( title );
        name.setFont( name.getFont( ).deriveFont( java.awt.Font.BOLD ) );
        final JPanel buttons = new JPanel( new FlowLayout( FlowLayout.LEFT, 2, 0 ) );
        final JButton upButton = new JButton( "↑" );
        upButton.setToolTipText( "Pasta de cima" );
        upButton.addActionListener( e -> up.run( ) );
        final JButton homeButton = new JButton( "Início" );
        homeButton.setToolTipText( "Pastas e discos" );
        homeButton.addActionListener( e -> home.run( ) );
        buttons.add( upButton );
        buttons.add( homeButton );
        top.add( name, BorderLayout.NORTH );
        top.add( buttons, BorderLayout.WEST );
        top.add( place, BorderLayout.CENTER );
        side.add( top, BorderLayout.NORTH );
        side.add( new JScrollPane( list ), BorderLayout.CENTER );
        side.setPreferredSize( new Dimension( 380, 400 ) );
        return side;
    }

    private static void opener( final JList<?> list, final Runnable open )
    {
        list.addMouseListener( new MouseAdapter( )
        {
            @Override
            public void mouseClicked( final MouseEvent e )
            {
                if( e.getClickCount( ) == 2 && SwingUtilities.isLeftMouseButton( e ) )
                {
                    open.run( );
                }
            }
        } );
        list.addKeyListener( new KeyAdapter( )
        {
            @Override
            public void keyPressed( final KeyEvent e )
            {
                if( e.getKeyCode( ) == KeyEvent.VK_ENTER )
                {
                    open.run( );
                }
            }
        } );
    }

    private void updateButtons( )
    {
        sendButton.setEnabled( !remoteFolder.isEmpty( ) && localList.getSelectedValuesList( ).stream( ).anyMatch( File::isFile ) );
        bringButton.setEnabled( localFolder != null && remoteList.getSelectedValuesList( ).stream( ).anyMatch( item -> !item.get( "d" ).getAsBoolean( ) ) );
    }

    private void tell( final String text )
    {
        SwingUtilities.invokeLater( ( ) -> state.setText( text ) );
    }

    // ---------------------------------------------------------------- this computer

    private void openLocal( final File folder )
    {
        localFolder = folder;
        localItems.clear( );
        final File[ ] inside = folder == null ? File.listRoots( ) : folder.listFiles( file -> !file.isHidden( ) );
        if( inside != null )
        {
            Arrays.stream( inside ).sorted( Comparator.comparing( ( File file ) -> !file.isDirectory( ) )
                                                      .thenComparing( File::getName, String.CASE_INSENSITIVE_ORDER ) )
                  .forEach( localItems::addElement );
        }
        localPlace.setText( folder == null ? "Discos" : folder.getPath( ) );
        localPlace.setToolTipText( localPlace.getText( ) );
        updateButtons( );
    }

    private void localUp( )
    {
        openLocal( localFolder == null ? null : localFolder.getParentFile( ) );
    }

    private void localHome( )
    {
        openLocal( Path.of( System.getProperty( "user.home" ) ).toFile( ) );
    }

    private void sendFiles( )
    {
        sendFiles( localList.getSelectedValuesList( ).stream( ).filter( File::isFile ).toList( ) );
    }

    /** Up to the server, then into the folder open there. */
    private void sendFiles( final List<File> files )
    {
        if( files.isEmpty( ) )
        {
            return;
        }
        if( remoteFolder.isEmpty( ) )
        {
            tell( "Abra uma pasta lá primeiro." );
            return;
        }
        final String folder = remoteFolder;
        tell( files.size( ) == 1 ? "Mandando \"" + files.get( 0 ).getName( ) + "\"..." : "Mandando " + files.size( ) + " arquivos..." );
        Assistant.sendCopied( computer, files, ( ids, error ) ->
        {
            if( error != null )
            {
                tell( error );
                return;
            }
            final JsonObject message = RemoteViewer.message( "recebe" );
            final JsonArray list = new JsonArray( );
            ids.forEach( list::add );
            message.add( "ids", list );
            message.addProperty( "p", folder );
            message.addProperty( "n", ++asked );
            send.accept( message );
            tell( "Guardando lá..." );
        } );
    }

    // ---------------------------------------------------------------- the other computer

    private void openRemote( final String folder )
    {
        tell( "Abrindo..." );
        final JsonObject message = RemoteViewer.message( "pasta" );
        message.addProperty( "p", folder );
        send.accept( message );
    }

    private void bring( )
    {
        final List<String> paths = remoteList.getSelectedValuesList( ).stream( ).filter( item -> !item.get( "d" ).getAsBoolean( ) )
                                             .map( item -> item.get( "c" ).getAsString( ) ).toList( );
        if( paths.isEmpty( ) || localFolder == null )
        {
            return;
        }
        final JsonObject message = RemoteViewer.message( "baixa" );
        final JsonArray list = new JsonArray( );
        paths.forEach( list::add );
        message.add( "p", list );
        message.addProperty( "n", ++asked );
        send.accept( message );
        tell( paths.size( ) == 1 ? "Pedindo o arquivo lá..." : "Pedindo " + paths.size( ) + " arquivos lá..." );
    }

    /** A folder there. Swing thread. */
    void folder( final JsonObject message )
    {
        if( message.has( "erro" ) )
        {
            state.setText( message.get( "erro" ).getAsString( ) );
            return;
        }
        remoteFolder = message.get( "p" ).getAsString( );
        remoteAbove = message.has( "pai" ) ? message.get( "pai" ).getAsString( ) : "";
        remoteItems.clear( );
        for( final JsonElement item : message.getAsJsonArray( "itens" ) )
        {
            remoteItems.addElement( item.getAsJsonObject( ) );
        }
        remotePlace.setText( remoteFolder.isEmpty( ) ? "Início" : remoteFolder );
        remotePlace.setToolTipText( remotePlace.getText( ) );
        state.setText( remoteItems.isEmpty( ) ? "Pasta vazia." : " " );
        updateButtons( );
    }

    /** The files asked for are on the server: here they go into the folder open. Swing thread. */
    void brought( final JsonObject message )
    {
        if( message.has( "erro" ) )
        {
            state.setText( message.get( "erro" ).getAsString( ) );
            return;
        }
        final File folder = localFolder;
        final List<CompletableFuture<Path>> coming = new ArrayList<>( );
        for( final JsonElement file : message.getAsJsonArray( "arquivos" ) )
        {
            coming.add( FileTransfer.arrival( file.getAsJsonObject( ).get( "id" ).getAsString( ) ).copy( ) );
        }
        state.setText( "Trazendo..." );
        CompletableFuture.allOf( coming.toArray( CompletableFuture[ ]::new ) ).orTimeout( 30, TimeUnit.MINUTES ).whenComplete( ( nothing, error ) ->
        {
            if( error != null )
            {
                tell( error.getCause( ) instanceof IOException ? error.getCause( ).getMessage( ) : "Os arquivos não chegaram aqui." );
                return;
            }
            try
            {
                for( final CompletableFuture<Path> one : coming )
                {
                    RemoteFiles.put( one.join( ), folder.toPath( ) );
                }
                tell( coming.size( ) == 1 ? "Arquivo trazido para " + folder.getName( ) + "." : coming.size( ) + " arquivos trazidos para " + folder.getName( ) + "." );
                SwingUtilities.invokeLater( ( ) ->
                {
                    if( folder.equals( localFolder ) )
                    {
                        openLocal( folder );
                    }
                } );
            }
            catch( final IOException e )
            {
                tell( e.getMessage( ) );
            }
        } );
    }

    /** The files sent are in the folder there. Swing thread. */
    void received( final JsonObject message )
    {
        if( message.has( "erro" ) )
        {
            state.setText( message.get( "erro" ).getAsString( ) );
            return;
        }
        final int count = message.get( "quantos" ).getAsInt( );
        state.setText( count == 1 ? "Arquivo guardado lá." : count + " arquivos guardados lá." );
        if( message.get( "p" ).getAsString( ).equals( remoteFolder ) )
        {
            openRemote( remoteFolder );
        }
    }

    private static String size( final long bytes )
    {
        return bytes < 1_000 ? bytes + " B" : bytes < 1_000_000 ? Math.round( bytes / 1e3 ) + " kB"
             : bytes < 1_000_000_000 ? String.format( "%.1f MB", bytes / 1e6 ) : String.format( "%.1f GB", bytes / 1e9 );
    }
}
