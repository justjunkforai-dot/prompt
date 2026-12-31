package com.transformer.anyformat.music

import com.transformer.anyformat.pc.Desk

/** On a phone the player lives in a service. A PC only wants to be told what plays: for its own media window, the keyboard's keys and the taskbar. */
object PlayerService { fun tell() = Desk.tell() }
/** On a phone the widgets. */
object WidgetFeed { fun start() {}; fun soon() = Desk.tell() }
