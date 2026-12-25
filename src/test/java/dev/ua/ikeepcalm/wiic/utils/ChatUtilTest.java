package dev.ua.ikeepcalm.wiic.utils;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChatUtilTest {

    @Test
    void labelsALineOnce() {
        assertEquals("<glyph:mysterria_chat_reward> Market » Sold.", plain("Sold.", true));
        assertEquals("<glyph:mysterria_chat_warning> Market » No.", plain("<#FF8080>No.", true));
        assertEquals("Market » No.", plain("<red>No.", false));
        assertEquals("<glyph:mysterria_chat_reward> Fence » Sold.",
                plain("<white><glyph:mysterria_chat_reward></white> <#FFCF72>Fence</#FFCF72> » Sold.", true));
    }

    private static String plain(String text, boolean icon) {
        return PlainTextComponentSerializer.plainText().serialize(ChatUtil.line(ChatUtil.MARKET, text, icon));
    }
}
