package com.privacychat.app;

import java.util.Locale;

final class ChatTextTools {
    private ChatTextTools() {}
    static String reply(String body) {
        String value=body==null||body.trim().isEmpty()?"Shared photo":body;
        if(value.length()>500) {
            int end=500;
            if(Character.isHighSurrogate(value.charAt(end-1)))end--;
            value=value.substring(0,end)+"…";
        }
        return "> "+value.replace("\n","\n> ")+"\n\n";
    }
    static boolean matches(String body,String query) {
        return body!=null&&query!=null&&!query.trim().isEmpty()
                &&body.toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT));
    }
}
