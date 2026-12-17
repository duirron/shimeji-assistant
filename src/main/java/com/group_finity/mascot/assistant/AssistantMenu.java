package com.group_finity.mascot.assistant;

import java.util.List;
import java.util.Map;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.notify.NotifyService;
import com.sun.jna.Platform;

/**
 * The "Assistente" submenu of the shimeji's right-click menu: everything the voice commands
 * do, as menu items. Each item runs the same request as the spoken phrase.
 */
public final class AssistantMenu
{
    private AssistantMenu( )
    {
    }

    public static JMenu build( final Mascot mascot )
    {
        final JMenu menu = new JMenu( "Assistente" );

        item( menu, "Pedir algo... (digitar)", ( ) -> Assistant.askTyped( mascot ) );
        menu.addSeparator( );

        item( menu, "Que horas são?", say( "que horas são" ) );
        item( menu, "Que dia é hoje?", say( "que dia é hoje" ) );
        item( menu, "Como está o clima?", Assistant::tellWeather );
        item( menu, "Trocar a cidade do clima...", Assistant::askWeatherCity );
        item( menu, "O que eu tenho hoje? (agenda)", say( "o que eu tenho hoje" ) );
        item( menu, "Qual a próxima reunião?", say( "qual é a minha próxima reunião" ) );

        final JMenu reminders = new JMenu( "Lembretes" );
        item( reminders, "Novo lembrete...", ( ) -> Assistant.askFromMenu( mascot,
                "Me lembra de quê e quando?\n(ex.: em 20 minutos de ligar pro cliente,\nàs 15:30 de buscar o carro)", "me lembra " ) );
        item( reminders, "Meus lembretes", say( "quais são os meus lembretes" ) );
        item( reminders, "Apagar todos", say( "apaga os lembretes" ) );
        menu.add( reminders );

        final JMenu focus = new JMenu( "Modo foco" );
        item( focus, "25 minutos", say( "modo foco 25 minutos" ) );
        item( focus, "50 minutos", say( "modo foco 50 minutos" ) );
        item( focus, "1 hora", say( "modo foco 1 hora" ) );
        item( focus, "Encerrar o foco", say( "fim do foco" ) );
        menu.add( focus );
        menu.addSeparator( );

        item( menu, "Abrir o AnyDesk", say( "abre o anydesk" ) );
        if( Platform.isWindows( ) )
        {
            item( menu, "Travar o computador", say( "trava o computador" ) );
        }
        item( menu, "Como está o computador?", say( "como está o computador" ) );
        item( menu, "Como está o servidor?", say( "como está o servidor" ) );
        item( menu, "Qual build quebrou?", say( "qual build quebrou" ) );
        item( menu, "Vem aqui", say( "vem aqui" ) );
        if( Assistant.hasServer( ) )
        {
            menu.addSeparator( );
            item( menu, "Ver outra tela...", say( "mostra a tela" ) );
            item( menu, "Mandar arquivo...", say( "manda um arquivo" ) );
            item( menu, "Mandar um print desta tela...", say( "manda um print" ) );
            item( menu, "Arquivos recebidos", say( "abre os arquivos recebidos" ) );
            item( menu, "Alguém tentou entrar no painel?", say( "alguém tentou entrar no painel" ) );
            menu.addSeparator( );
        }
        for( final Map.Entry<String, String> open : Assistant.customOpens( ).entrySet( ) )
        {
            item( menu, "Abrir " + open.getValue( ), say( open.getKey( ) ) );
        }
        menu.addSeparator( );

        if( Assistant.isVoiceSupported( ) )
        {
            final JCheckBoxMenuItem voice = new JCheckBoxMenuItem( "Escutar comandos de voz", Assistant.isVoiceEnabled( ) );
            voice.addItemListener( event -> Assistant.setVoiceEnabled( voice.isSelected( ) ) );
            menu.add( voice );
        }
        if( ClaudeRemote.isSupported( ) )
        {
            final JCheckBoxMenuItem whatsapp = new JCheckBoxMenuItem( "Avisar do WhatsApp", NotifyService.isWhatsAppOn( ) );
            whatsapp.setToolTipText( "Diz quem falou com você, mesmo com o WhatsApp minimizado, no lugar do aviso do Windows" );
            whatsapp.addItemListener( event -> NotifyService.setWhatsAppOn( whatsapp.isSelected( ) ) );
            menu.add( whatsapp );
            item( menu, "Tem email novo?", say( "tem email novo" ) );
            item( menu, "Configurar e-mail...", NotifyService::setupMail );
            if( NotifyService.canSendMail( ) )
            {
                item( menu, "Escrever e-mail...", NotifyService::writeMail );
            }
            final JCheckBoxMenuItem access = new JCheckBoxMenuItem( "Deixar acessar este computador", Assistant.isRemoteAllowed( ) );
            access.setToolTipText( "O painel do servidor e os seus outros computadores podem ver e controlar este computador inteiro" );
            access.addItemListener( event -> Assistant.setRemoteAllowed( access.isSelected( ) ) );
            menu.add( access );
            final JCheckBoxMenuItem share = new JCheckBoxMenuItem( "Deixar ver o Claude daqui", Assistant.isClaudeShared( ) );
            share.setToolTipText( "Os seus outros computadores podem ver e responder o Claude do VS Code deste computador" );
            share.addItemListener( event -> Assistant.setClaudeShared( share.isSelected( ) ) );
            menu.add( share );
        }
        item( menu, "Conectar ao servidor...", ( ) -> Assistant.setupServer( mascot ) );
        item( menu, "O que você sabe fazer?", say( "ajuda" ) );
        return menu;
    }

    /** "Outros computadores": everything to do with each Aizen connected to the server. */
    public static JMenu buildOthers( final Mascot mascot )
    {
        final JMenu others = new JMenu( "Outros computadores" );
        final List<RemotePeer> peers = Assistant.currentPeers( );
        if( peers.isEmpty( ) )
        {
            final JMenuItem none = new JMenuItem( "Nenhum outro computador conectado" );
            none.setEnabled( false );
            others.add( none );
        }
        for( final RemotePeer peer : peers )
        {
            final String where = peer.mainSpoken( );
            final JMenu computer = new JMenu( peer.name( ) );
            item( computer, "Conversar...", ( ) -> Assistant.openConversation( peer.name( ) ) );
            item( computer, "Mandar mensagem...", ( ) -> Assistant.askFromMenu( mascot,
                    "O que eu digo para " + peer.name( ) + "?", "manda mensagem " + where + ": " ) );
            item( computer, "Mandar arquivo...", ( ) -> Assistant.chooseFiles( peer.name( ) ) );
            item( computer, "Vibrar (chamar atenção)", ( ) -> Assistant.nudge( peer.name( ) ) );
            item( computer, "Chamar", say( "chama " + where ) );
            computer.addSeparator( );
            item( computer, "Ver e controlar a tela de lá...", ( ) -> Assistant.openRemoteScreen( peer.name( ) ) );
            item( computer, "Ver e responder o Claude de lá...", ( ) -> Assistant.openClaude( peer.name( ) ) );
            computer.addSeparator( );
            item( computer, "Como está?", say( "como está o computador " + where ) );
            item( computer, "Abrir o AnyDesk lá", say( "abre o anydesk " + where ) );
            item( computer, "Travar lá", say( "trava o computador " + where ) );
            item( computer, "Ligar (pelo servidor)", say( "liga o computador " + where ) );
            others.add( computer );
        }
        if( Assistant.hasServer( ) )
        {
            others.addSeparator( );
            item( others, "Mandar arquivo para o painel (celular)...", ( ) -> Assistant.chooseFiles( FileTransfer.PANEL ) );
        }
        return others;
    }

    private static Runnable say( final String request )
    {
        return ( ) -> Assistant.runFromMenu( request );
    }

    private static void item( final JMenu menu, final String label, final Runnable action )
    {
        final JMenuItem item = new JMenuItem( label );
        item.addActionListener( event -> action.run( ) );
        menu.add( item );
    }
}
