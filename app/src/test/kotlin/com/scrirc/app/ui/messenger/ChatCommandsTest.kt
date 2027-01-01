package com.scrirc.app.ui.messenger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatCommandsTest {

    @Test
    fun plainTextIsSentAsMessage() {
        assertEquals(ChatCommand.Send("привет мир"), ChatCommands.parse("  привет мир  "))
    }

    @Test
    fun emptyInputIsIgnored() {
        assertEquals(ChatCommand.Empty, ChatCommands.parse("   "))
        assertEquals(ChatCommand.Empty, ChatCommands.parse("/say   "))
    }

    @Test
    fun meBecomesAction() {
        assertEquals(ChatCommand.Action("машет рукой"), ChatCommands.parse("/me машет рукой"))
        assertEquals(ChatCommand.Action("waves"), ChatCommands.parse("  /ME   waves "))
        assertEquals(ChatCommand.Help, ChatCommands.parse("/me"))
    }

    @Test
    fun joinAndAliases() {
        assertEquals(ChatCommand.Join("#scrirc"), ChatCommands.parse("/join #scrirc"))
        assertEquals(ChatCommand.Join("ебланенко"), ChatCommands.parse("/j ебланенко"))
        assertEquals(ChatCommand.Help, ChatCommands.parse("/join"))
    }

    @Test
    fun sayAllowsLeadingSlashMessage() {
        assertEquals(ChatCommand.Send("/join is not a command now"), ChatCommands.parse("/say /join is not a command now"))
    }

    @Test
    fun leaveAndClose() {
        assertEquals(ChatCommand.Leave, ChatCommands.parse("/leave"))
        assertEquals(ChatCommand.Leave, ChatCommands.parse("/part"))
        assertEquals(ChatCommand.Close, ChatCommands.parse("/close"))
    }

    @Test
    fun queryAndMsgOpenPrivateChat() {
        assertEquals(ChatCommand.Query("denis"), ChatCommands.parse("/query denis"))
        assertEquals(ChatCommand.Query("denis"), ChatCommands.parse("/q denis"))
        assertEquals(ChatCommand.Query("denis", "привет мир"), ChatCommands.parse("/msg denis привет мир"))
        assertEquals(ChatCommand.Query("denis"), ChatCommands.parse("/msg denis"))
        assertEquals(ChatCommand.Help, ChatCommands.parse("/msg"))
    }

    @Test
    fun helpAndUnknown() {
        assertEquals(ChatCommand.Help, ChatCommands.parse("/help"))
        assertEquals(ChatCommand.Help, ChatCommands.parse("/?"))
        val unknown = ChatCommands.parse("/PARTY #x")
        assertTrue(unknown is ChatCommand.Unknown)
        assertEquals("party", (unknown as ChatCommand.Unknown).name)
    }
}
