package com.group_finity.mascot.assistant;

import java.util.List;

/**
 * Another computer connected to the same server.
 *
 * @param name   its name on the server (for example "casa" or "pedro")
 * @param spoken how it is said in a request, lower case with accents (for example "em casa",
 *               "pro pedro", "o pedro"); the first is the one shown
 */
record RemotePeer( String name, List<String> spoken )
{
    String mainSpoken( )
    {
        return spoken.get( 0 );
    }
}
