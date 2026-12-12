package com.wrapped.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class OwnMessageMatcherTest {
    @Test
    void senderToken() {
        assertEquals(Optional.of("Bob"), OwnMessageMatcher.sender("Guild > Bob: hi"));
        assertEquals(Optional.of("Bob"), OwnMessageMatcher.sender("<Bob> hi"));
        assertEquals(Optional.empty(), OwnMessageMatcher.sender("iCJH was slain by Zombie"));
    }

    @Test
    void rankedLine() {
        assertEquals(Optional.of("me"), OwnMessageMatcher.ownMessage("[25\u2042] MINER iCJH: me", "iCJH"));
    }

    @Test
    void angleBrackets() {
        assertEquals(Optional.of("hello"), OwnMessageMatcher.ownMessage("<iCJH> hello", "iCJH"));
    }

    @Test
    void otherPlayerWithSimilarName() {
        assertEquals(Optional.empty(), OwnMessageMatcher.ownMessage("PvP \u00bb iCJHx: hi", "iCJH"));
    }

    @Test
    void nameInsideBodyIsNotSender() {
        assertEquals(Optional.empty(), OwnMessageMatcher.ownMessage("yoyo: iCJH: hi", "iCJH"));
    }

    @Test
    void prefixThenSender() {
        assertEquals(Optional.of("hi"), OwnMessageMatcher.ownMessage("PvP \u00bb iCJH: hi", "iCJH"));
    }

    @Test
    void bulletAndPipeSeparators() {
        assertEquals(Optional.of("bosses"), OwnMessageMatcher.ownMessage("ᴍᴇᴍʙᴇʀ Clatato • bosses", "Clatato"));
        assertEquals(Optional.of("im stuck"), OwnMessageMatcher.ownMessage("Clatato | im stuck", "Clatato"));
        assertEquals(Optional.of("cjh"), OwnMessageMatcher.ownMessage("STAFF | Clatato: cjh", "Clatato"));
        assertEquals(Optional.of("hey"), OwnMessageMatcher.ownMessage("Clatato → hey", "Clatato"));
        assertEquals(Optional.empty(), OwnMessageMatcher.ownMessage("OWNER iCJH • @Clatato", "Clatato"));
    }

    @Test
    void spritesAndHeadsAreNotWords() {
        assertEquals(Optional.of("rip"), OwnMessageMatcher.ownMessage(
                OwnMessageMatcher.plain("PLAYER [[spark_6@particles]1] MCPlayGuy: rip"), "MCPlayGuy"));
        assertEquals(Optional.of("[Emerald Tool (#2) ]"), OwnMessageMatcher.ownMessage(
                OwnMessageMatcher.plain("[4⁎] DEVELOPER iCJH: [Emerald Tool (#2) [item/diamond_pickaxe@items]]"), "iCJH"));
        assertEquals(Optional.of("hi"), OwnMessageMatcher.ownMessage(
                OwnMessageMatcher.plain("[iCJH head] MEMBER iCJH • hi"), "iCJH"));
        assertEquals("iCJH was pummelled by Fantasm__",
                OwnMessageMatcher.plain("iCJH [iCJH head] was pummelled by Fantasm__ [Fantasm__ head]"));
        assertEquals("a [b] c@d", OwnMessageMatcher.plain("a [b] c@d"));
    }

    @Test
    void tagAfterNameIsNotPartOfMessage() {
        assertEquals(Optional.of("hi"), OwnMessageMatcher.ownMessage("[18⁑] DEVELOPER iCJH [I ❦ iCJH] » hi", "iCJH"));
        assertEquals(Optional.of("gg"), OwnMessageMatcher.ownMessage("Guild > [MVP+] Bob [STAFF] [VIP]: gg", "Bob"));
        assertEquals(Optional.empty(), OwnMessageMatcher.ownMessage("[39⭒] MOD Cqttxrs [I ❦ iCJH] » el tator", "iCJH"));
        assertEquals(Optional.of("Cqttxrs"), OwnMessageMatcher.sender("[39⭒] MOD Cqttxrs [I ❦ iCJH] » el tator"));
    }

    @Test
    void commandEchoIsNotAMessage() {
        assertEquals(Optional.empty(), OwnMessageMatcher.ownMessage("COMMAND SPY » Clatato: /tp @s icjh", "Clatato"));
    }
}
