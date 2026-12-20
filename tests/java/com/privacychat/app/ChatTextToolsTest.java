package com.privacychat.app;
public class ChatTextToolsTest {
    public static void main(String[] args) {
        if(!ChatTextTools.matches("Hello WORLD"," world "))throw new AssertionError("case-insensitive search");
        if(ChatTextTools.matches("hello"," "))throw new AssertionError("empty search");
        if(!ChatTextTools.matches("खाजगी संदेश","संदेश"))throw new AssertionError("Marathi search");
        if(!ChatTextTools.reply("First\nSecond").equals("> First\n> Second\n\n"))throw new AssertionError("quote");
        if(!ChatTextTools.reply("").contains("Shared photo"))throw new AssertionError("photo reply");
        if(ChatTextTools.reply("a".repeat(4000)).length()>510)throw new AssertionError("quote cap");
        System.out.println("PASS quote, multilingual search and length guard");
    }
}
