package com.hejitech.kiln.core

import com.hejitech.kiln.core.acp.TurnError
import org.junit.Assert.assertEquals
import org.junit.Test

class TurnErrorTest {
    @Test fun anUnreachableServerSaysSo() = assertEquals(
        "Couldn't reach kiln-gemma4-26b (127.0.0.1:11434). Check that it's running and this phone can reach it, then send again. (Connection error.: other side closed (UND_ERR_SOCKET))",
        TurnError.explain("Internal error: turn failed: Connection error.: other side closed (UND_ERR_SOCKET)", "kiln-gemma4-26b", "127.0.0.1:11434"),
    )

    @Test fun aRefusedKey() = assertEquals(
        "deepseek-v4-flash (DeepSeek) didn't accept the key. Check it in Settings → Main model. (401 Unauthorized)",
        TurnError.explain("turn failed: 401 Unauthorized", "deepseek-v4-flash", "DeepSeek"),
    )

    @Test fun anythingElseKeepsItsWords() =
        assertEquals("Something odd happened", TurnError.explain("Internal error: something odd happened", "m", null))

    @Test fun nothingAtAll() = assertEquals("The request failed", TurnError.explain(null, null, null))
}
