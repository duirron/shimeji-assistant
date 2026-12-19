package com.group_finity.mascot.assistant;

import java.awt.Font;
import java.util.List;
import java.util.Map;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.menu.MenuIcon;
import com.group_finity.mascot.notify.NotifyService;
import com.sun.jna.Platform;

/**
 * The shimeji's right-click menu: what is used most at the top, then the other computers,
 * the day (reminders, focus, calendar, e-mail), and at the end the Aizen himself and the
 * settings. Each item runs the same request as the spoken phrase.
 */
public final class AssistantMenu
{
    /** What belongs to the shimeji itself, made by Mascot (its behaviours, the lock...). */
    public record ShimejiItems( JMenuItem follow, JMenu gestures, JMenu behaviours, JMenuItem pause, JMenu allowed,
                                JMenuItem restore, JMenuItem statistics, JMenuItem lockSetup, JCheckBoxMenuItem lockOn,
                                JMenuItem close )
    {
    }

    private AssistantMenu( )
    {
    }

    /** Fills the right-click menu. */
    public static void fill( final JPopupMenu popup, final Mascot mascot, final ShimejiItems shimeji )
    {
        final boolean server = Assistant.hasServer( );
        final boolean windows = Platform.isWindows( );

        final JMenuItem ask = item( popup, 0x1F4AC, "Pedir algo...", ( ) -> Assistant.askTyped( mascot ) );
        ask.setFont( ask.getFont( ).deriveFont( Font.BOLD ) );
        ask.setToolTipText( "Digite um pedido, como \"me lembra em 20 minutos de ligar\" ou \"manda mensagem pro trabalho\"" );
        if( Assistant.isVoiceSupported( ) )
        {
            final JCheckBoxMenuItem voice = check( popup, 0x1F3A4, "Escutar comandos de voz", Assistant.isVoiceEnabled( ) );
            voice.setToolTipText( "Diga \"Aizen, ...\" no microfone" );
            voice.addItemListener( event -> Assistant.setVoiceEnabled( voice.isSelected( ) ) );
        }
        item( popup, 0x2600, "Como está o clima?", Assistant::tellWeather );
        popup.addSeparator( );

        if( server )
        {
            popup.add( others( mascot ) );
            item( popup, 0x1F4CE, "Mandar arquivo...", say( "manda um arquivo" ) );
            item( popup, 0x1F4F7, "Mandar um print desta tela...", say( "manda um print" ) );
            item( popup, 0x1F4C2, "Arquivos recebidos", say( "abre os arquivos recebidos" ) );
        }
        else
        {
            final JMenuItem join = item( popup, 0x1F5A5, "Ligar aos outros computadores...", ( ) -> Assistant.setupServer( mascot ) );
            join.setToolTipText( "Conecta este Aizen ao seu servidor: mensagens, arquivos e a tela dos outros computadores" );
        }
        popup.addSeparator( );

        final JMenu reminders = submenu( popup, 0x23F0, "Lembretes" );
        item( reminders, 0, "Novo lembrete...", ( ) -> Assistant.askFromMenu( mascot,
                "Me lembra de quê e quando?\n(ex.: em 20 minutos de ligar pro cliente,\nàs 15:30 de buscar o carro)", "me lembra " ) );
        item( reminders, 0, "Meus lembretes", say( "quais são os meus lembretes" ) );
        item( reminders, 0, "Apagar todos", say( "apaga os lembretes" ) );

        final JMenu focus = submenu( popup, 0x1F3AF, "Modo foco" );
        focus.setToolTipText( "Os avisos esperam até o fim; as mensagens das pessoas continuam chegando" );
        item( focus, 0, "25 minutos", say( "modo foco 25 minutos" ) );
        item( focus, 0, "50 minutos", say( "modo foco 50 minutos" ) );
        item( focus, 0, "1 hora", say( "modo foco 1 hora" ) );
        item( focus, 0, "Encerrar o foco", say( "fim do foco" ) );

        final JMenu agenda = submenu( popup, 0x1F4C5, "Agenda" );
        item( agenda, 0, "O que eu tenho hoje?", say( "o que eu tenho hoje" ) );
        item( agenda, 0, "Qual a próxima reunião?", say( "qual é a minha próxima reunião" ) );

        if( ClaudeRemote.isSupported( ) )
        {
            final JMenu mail = submenu( popup, 0x2709, "E-mail e WhatsApp" );
            item( mail, 0, "Tem e-mail novo?", say( "tem email novo" ) );
            if( NotifyService.canSendMail( ) )
            {
                item( mail, 0, "Escrever e-mail...", NotifyService::writeMail );
            }
            item( mail, 0, "Configurar o e-mail...", NotifyService::setupMail );
            mail.addSeparator( );
            final JCheckBoxMenuItem whatsapp = check( mail, 0, "Avisar do WhatsApp", NotifyService.isWhatsAppOn( ) );
            whatsapp.setToolTipText( "Diz quem falou com você, mesmo com o WhatsApp minimizado, no lugar do aviso do Windows" );
            whatsapp.addItemListener( event -> NotifyService.setWhatsAppOn( whatsapp.isSelected( ) ) );
        }

        final JMenu computer = submenu( popup, 0x1F4BB, "Este computador" );
        item( computer, 0, "Como está?", say( "como está o computador" ) );
        if( windows )
        {
            item( computer, 0, "Travar", say( "trava o computador" ) );
        }
        item( computer, 0, "Abrir o AnyDesk", say( "abre o anydesk" ) );
        for( final Map.Entry<String, String> open : Assistant.customOpens( ).entrySet( ) )
        {
            item( computer, 0, "Abrir " + open.getValue( ), say( open.getKey( ) ) );
        }
        computer.addSeparator( );
        item( computer, 0, "Como está o servidor?", say( "como está o servidor" ) );
        item( computer, 0, "Qual build quebrou?", say( "qual build quebrou" ) );
        if( server )
        {
            item( computer, 0, "Alguém tentou entrar no painel?", say( "alguém tentou entrar no painel" ) );
        }
        popup.addSeparator( );

        final JMenu aizen = submenu( popup, 0x1F3AD, "Aizen" );
        item( aizen, 0, "Vem aqui", say( "vem aqui" ) ).setIcon( icon( 0 ) );
        add( aizen, shimeji.follow( ) );
        add( aizen, shimeji.gestures( ) );
        add( aizen, shimeji.behaviours( ) );
        add( aizen, shimeji.pause( ) );
        aizen.addSeparator( );
        add( aizen, shimeji.allowed( ) );
        add( aizen, shimeji.restore( ) );
        add( aizen, shimeji.statistics( ) );

        final JMenu settings = submenu( popup, 0x2699, "Configurações" );
        if( shimeji.lockOn( ) != null )
        {
            add( settings, shimeji.lockOn( ) );
            add( settings, shimeji.lockSetup( ) );
            settings.addSeparator( );
        }
        if( ClaudeRemote.isSupported( ) )
        {
            final JCheckBoxMenuItem access = check( settings, 0, "Deixar acessar este computador", Assistant.isRemoteAllowed( ) );
            access.setToolTipText( "O painel do servidor e os seus outros computadores podem ver e controlar este computador inteiro" );
            access.addItemListener( event -> Assistant.setRemoteAllowed( access.isSelected( ) ) );
            final JCheckBoxMenuItem share = check( settings, 0, "Deixar ver o Claude daqui", Assistant.isClaudeShared( ) );
            share.setToolTipText( "Os seus outros computadores podem ver e responder o Claude do VS Code deste computador" );
            share.addItemListener( event -> Assistant.setClaudeShared( share.isSelected( ) ) );
            settings.addSeparator( );
        }
        final JCheckBoxMenuItem arrow = check( settings, 0, "Brincar com a seta do mouse", Assistant.isPlaying( mascot, CursorPlay.SETTING ) );
        arrow.setToolTipText( "Quando a seta fica parada um tempo, ele vai buscar e joga longe. Mexer no mouse acaba a brincadeira" );
        arrow.addItemListener( event -> Assistant.setPlaying( mascot, CursorPlay.SETTING, arrow.isSelected( ) ) );
        final JCheckBoxMenuItem windowsGame = check( settings, 0, "Empurrar as janelas", Assistant.isPlaying( mascot, "Throwing" ) );
        windowsGame.setToolTipText( "De vez em quando ele empurra para o lado a janela que não está maximizada (sempre fica um pedaço na tela)" );
        windowsGame.addItemListener( event -> Assistant.setPlaying( mascot, "Throwing", windowsGame.isSelected( ) ) );
        settings.addSeparator( );
        item( settings, 0, "Trocar a cidade do clima...", Assistant::askWeatherCityNow );
        item( settings, 0, server ? "Conectar ao servidor de novo..." : "Conectar ao servidor...", ( ) -> Assistant.setupServer( mascot ) );

        item( popup, 0x2753, "O que você sabe fazer?", say( "ajuda" ) );
        popup.addSeparator( );
        add( popup, shimeji.close( ) );
    }

    /** "Outros computadores": everything to do with each Aizen connected to the server. */
    private static JMenu others( final Mascot mascot )
    {
        final JMenu others = new JMenu( "Outros computadores" );
        others.setIcon( icon( 0x1F5A5 ) );
        final List<RemotePeer> peers = Assistant.currentPeers( );
        if( peers.isEmpty( ) )
        {
            final JMenuItem none = new JMenuItem( "Nenhum outro computador ligado agora" );
            none.setEnabled( false );
            others.add( none );
        }
        for( final RemotePeer peer : peers )
        {
            final String where = peer.mainSpoken( );
            final JMenu computer = submenu( others, 0x1F5A5, peer.name( ) );
            item( computer, 0x1F441, "Ver e controlar a tela...", ( ) -> Assistant.openRemoteScreen( peer.name( ) ) );
            item( computer, 0x1F4AC, "Conversar...", ( ) -> Assistant.openConversation( peer.name( ) ) );
            item( computer, 0x1F4CE, "Mandar arquivo...", ( ) -> Assistant.chooseFiles( peer.name( ) ) );
            item( computer, 0x2709, "Mandar mensagem...", ( ) -> Assistant.askFromMenu( mascot,
                    "O que eu digo para " + peer.name( ) + "?", "manda mensagem " + where + ": " ) );
            item( computer, 0x1F514, "Chamar a atenção (vibrar)", ( ) -> Assistant.nudge( peer.name( ) ) );
            item( computer, 0x1F4E3, "Chamar", say( "chama " + where ) );
            computer.addSeparator( );
            item( computer, 0, "Ver e responder o Claude de lá...", ( ) -> Assistant.openClaude( peer.name( ) ) );
            item( computer, 0, "Como está?", say( "como está o computador " + where ) );
            item( computer, 0, "Abrir o AnyDesk lá", say( "abre o anydesk " + where ) );
            item( computer, 0, "Travar lá", say( "trava o computador " + where ) );
            item( computer, 0, "Ligar (pelo servidor)", say( "liga o computador " + where ) );
        }
        others.addSeparator( );
        item( others, 0x1F4F1, "Mandar arquivo para o celular (painel)...", ( ) -> Assistant.chooseFiles( FileTransfer.PANEL ) );
        return others;
    }

    // ---------------------------------------------------------------- helpers

    private static Runnable say( final String request )
    {
        return ( ) -> Assistant.runFromMenu( request );
    }

    /** The menus follow the size of letters chosen for this screen (MenuDPI). */
    private static float scale( )
    {
        try
        {
            return Float.parseFloat( Main.getInstance( ).getProperties( ).getProperty( "MenuDPI", "96" ) ) / 96;
        }
        catch( final RuntimeException e )
        {
            return 1;
        }
    }

    /** A symbol, or an empty space of the same size so that the words of a menu line up. */
    private static javax.swing.Icon icon( final int codePoint )
    {
        if( codePoint != 0 )
        {
            return new MenuIcon( codePoint, scale( ) );
        }
        final int size = Math.round( 20 * scale( ) );
        return new javax.swing.ImageIcon( new java.awt.image.BufferedImage( size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB ) );
    }

    private static JMenuItem item( final JComponent menu, final int codePoint, final String label, final Runnable action )
    {
        final JMenuItem item = new JMenuItem( label, codePoint == 0 && menu instanceof JMenu ? null : icon( codePoint ) );
        item.addActionListener( event -> action.run( ) );
        menu.add( item );
        return item;
    }

    private static JCheckBoxMenuItem check( final JComponent menu, final int codePoint, final String label, final boolean on )
    {
        final JCheckBoxMenuItem item = new JCheckBoxMenuItem( label, on );
        if( codePoint != 0 )
        {
            item.setIcon( icon( codePoint ) );
        }
        menu.add( item );
        return item;
    }

    private static JMenu submenu( final JComponent parent, final int codePoint, final String label )
    {
        final JMenu menu = new JMenu( label );
        menu.setIcon( icon( codePoint ) );
        parent.add( menu );
        return menu;
    }

    private static void add( final JComponent menu, final JMenuItem item )
    {
        if( item != null && ( !( item instanceof JMenu sub ) || sub.getMenuComponentCount( ) > 0 ) )
        {
            if( item.getIcon( ) == null && !( item instanceof JCheckBoxMenuItem ) )
            {
                item.setIcon( icon( 0 ) ); // the submenus and the items line up
            }
            menu.add( item );
        }
    }
}
