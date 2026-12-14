package com.group_finity.mascot.notify;

/**
 * One message for the user, shown by the mascot peeking in from the edge of the screen.
 *
 * @param source  where it came from (for example "outlook", "calendar", "nextcloud", "claude")
 * @param title   short first line, shown in bold
 * @param message body text, may be empty
 * @param onClick what to do when the user clicks the speech bubble, or null
 * @param seconds how long to stay on screen before hiding by itself
 */
public record Notification( String source, String title, String message, Runnable onClick, int seconds )
{
    public Notification
    {
        title = title == null ? "" : title.strip( );
        message = message == null ? "" : message.strip( );
        if( seconds <= 0 )
        {
            seconds = 15;
        }
    }
}
