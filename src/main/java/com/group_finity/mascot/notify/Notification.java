package com.group_finity.mascot.notify;

/**
 * One message for the user, shown by the mascot peeking in from the edge of the screen.
 *
 * @param source  where it came from (for example "outlook", "calendar", "nextcloud", "claude")
 * @param title   short first line, shown in bold
 * @param message body text, may be empty
 * @param onClick what to do when the user clicks the speech bubble, or null
 * @param seconds how long to stay on screen before hiding by itself
 * @param gesture what the mascot does while it says it ("email"), null for the usual one of the
 *                source, "" to go on with what it was doing
 */
public record Notification( String source, String title, String message, Runnable onClick, int seconds, String gesture )
{
    public Notification( final String source, final String title, final String message, final Runnable onClick, final int seconds )
    {
        this( source, title, message, onClick, seconds, null );
    }

    public Notification
    {
        title = title == null ? "" : title.strip( );
        message = message == null ? "" : message.strip( );
        if( seconds <= 0 )
        {
            seconds = 15;
        }
        if( gesture == null )
        {
            gesture = switch( source == null ? "" : source )
            {
                case "outlook", "email", "nextcloud" -> "email";
                case "calendar" -> "agenda";
                case "whatsapp" -> "celular";
                case "claude" -> "notebook";
                case "lembrete" -> "despertador";
                case "mensagem" -> "megafone";
                case "servidor" -> "servidor";
                case "trava" -> "guarda";
                default -> "falando";
            };
        }
    }
}
