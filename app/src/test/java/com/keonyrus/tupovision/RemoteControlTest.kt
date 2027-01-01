package com.keonyrus.tupovision

import org.junit.Assert.*
import org.junit.Test

class RemoteControlTest {
  @Test fun voiceUsesOnlyTheSelectedMode() {
    assertTrue(RemoteControl.starts("Start with VIDEO.", true))
    assertTrue(RemoteControl.starts("Vision, start with video!", true))
    assertTrue(RemoteControl.starts("Start the conversation", false))
    assertFalse(RemoteControl.starts("Start with video", false))
    assertFalse(RemoteControl.starts("Start conversation", true))
  }

  @Test fun noPartialCommandsOrOrdinarySentences() {
    listOf("", "start", "start with", "video", "never start with video",
        "[unk] start with video", "start with video tomorrow", "restart with video",
        "how do I start with video?", "stop the conversation", "photo").forEach {
      assertFalse(it, RemoteControl.starts(it, true))
    }
    assertEquals(Commands.Action.QUESTION, Commands.parse("Please explain how to stop the conversation").action)
  }

  @Test fun stopWorksWithAndWithoutWakeWord() {
    listOf("stop the conversation", "Stop conversation.", "end the conversation!",
        "Vision, stop the conversation please", "Stop video", "Buddy stop the conversation").forEach {
      assertEquals(it, Commands.Action.STOP, Commands.spoken(it, "Buddy", 0.2f).action)
    }
  }

  @Test fun commandsAreNeverQuestionsInAnActiveSession() {
    assertEquals(Commands.Action.IGNORE, Commands.parse("Start with video").action)
    assertEquals(Commands.Action.IGNORE, Commands.parse("Start conversation").action)
    assertEquals(Commands.Action.STOP, Commands.parse("Stop the conversation.").action)
  }

  @Test fun existingPlaybackAndBufferingNeverTrigger() {
    val edge = RemoteControl.PlaybackEdge()
    assertFalse(edge.update(true, false, baseline = true))
    assertFalse(edge.update(false, false))
    assertFalse(edge.update(true, false))
    assertFalse(edge.update(false, true))
    assertFalse(edge.update(false, false))
    assertTrue(edge.update(true, false))
    assertFalse(edge.update(true, false))
  }

  @Test fun brandNewPlayingSessionAndDelayedPlaybackAreAcceptedOnce() {
    assertTrue(RemoteControl.PlaybackEdge().update(true, false))
    val edge = RemoteControl.PlaybackEdge()
    assertFalse(edge.update(false, true))
    assertFalse(edge.update(false, false))
    assertTrue(edge.update(true, false))
    assertFalse(edge.update(true, false))
    assertFalse(edge.update(false, true))
    assertTrue(edge.update(true, false))
  }

  @Test fun dontGuessACarOrAnArbitraryHeadsetIsTheGlasses() {
    listOf("Ray-Ban Meta 1234", "RayBan", "Oakley Meta", "RW Meta", "Ray Ban").forEach {
      assertTrue(RemoteControl.glassesName(it))
    }
    listOf("Car", "My Earbuds", "Phone", "Metal speaker", "").forEach {
      assertFalse(RemoteControl.glassesName(it))
    }
  }

  @Test fun frenchStartWorksInEitherMode() {
    listOf("Démarre la conversation", "démarrer la conversation.", "Commence la conversation s'il te plaît",
        "lance la discussion", "Assistant, démarre la vidéo !", "demarrez la conversation",
        "S’il vous plaît, démarrez la conversation").forEach {
      assertTrue(it, RemoteControl.starts(it, true))
      assertTrue(it, RemoteControl.starts(it, false))
    }
  }

  @Test fun frenchStopAlwaysStops() {
    listOf("Arrête la conversation", "arrêter la conversation", "Arrêtez la conversation, s’il vous plaît.",
        "arrêté la conversation", "Termine la conversation", "stop la conversation", "fin de la conversation",
        "assistant arrête la vidéo", "Arrête la conversation merci").forEach {
      assertEquals(it, RemoteControl.Command.STOP, RemoteControl.command(it))
      assertEquals(it, Commands.Action.STOP, Commands.spoken(it, "Bonjour", 0.2f).action)
    }
  }

  @Test fun frenchNegationsQuestionsAndNeighboursAreNotCommands() {
    (OfflineCommands.DECOYS + listOf("n’arrête pas la conversation", "ne démarre surtout pas la conversation",
        "est-ce que je démarre la conversation ?", "arrête la conversation demain", "arrête", "démarre",
        "peux-tu arrêter la lumière", "redémarre la conversation", "quelle conversation")).forEach {
      assertEquals(it, RemoteControl.Command.NONE, RemoteControl.command(it))
    }
  }

  /** What the offline recognizer can output must be what the app understands. */
  @Test fun offlineGrammarMatchesTheCommands() {
    OfflineCommands.STARTS.forEach { assertEquals(it, RemoteControl.Command.START, RemoteControl.command(it)) }
    OfflineCommands.STOPS.forEach { assertEquals(it, RemoteControl.Command.STOP, RemoteControl.command(it)) }
  }

  @Test fun frenchPhotoCommands() {
    listOf("photo", "Prends une photo", "prends-moi une photo", "fais une photo s’il te plaît",
        "Peux-tu prendre une photo ?", "est-ce que tu peux prendre une photo", "prends une photo de ça").forEach {
      assertEquals(it, Commands.Action.PHOTO, Commands.parse(it).action)
    }
    val request = Commands.parse("Prends une photo et lis l’étiquette à gauche.")
    assertEquals(Commands.Action.PHOTO, request.action)
    assertEquals("lis l’étiquette à gauche.", request.prompt)
  }

  @Test fun frenchQuestionsAboutTheViewAttachAnImage() {
    listOf("Qu’est-ce qu’il y a devant moi ?", "qu'est-ce qu'il y a devant moi", "Qu’y a-t-il devant moi ?",
        "qu'est-ce que tu vois", "Que vois-tu ?", "qu'est-ce que je regarde", "c’est quoi ça ?",
        "qu'est-ce que c'est que ça", "Décris ce que tu vois", "décris-moi la scène", "Lis ce texte",
        "lis-moi cette lettre s’il te plaît", "lis l'étiquette", "lis-moi ce qui est écrit",
        "dis-moi ce qu'il y a devant moi").forEach {
      assertEquals(it, Commands.Action.LOOK, Commands.parse(it).action)
    }
  }

  @Test fun ordinaryFrenchQuestionsStayQuestions() {
    listOf("Quelle heure est-il ?", "ne prends pas de photo", "comment prendre une belle photo",
        "lis-tu le journal tous les jours", "raconte-moi une histoire", "où est la photo de ma sœur").forEach {
      assertEquals(it, Commands.Action.QUESTION, Commands.parse(it).action)
    }
  }

  @Test fun liveTranscriptStopsOnlyOnACompleteLastSentence() {
    listOf("Arrête la conversation", "Merci. Arrête la conversation.", "D’accord ! Stop la conversation").forEach {
      assertTrue(it, Commands.endsWithStop(it))
    }
    listOf("", "Comment arrêter la conversation", "Arrête la conversation demain",
        "J’ai fini la conversation avec ma fille", "Arrête la conversation. Non, continue.").forEach {
      assertFalse(it, Commands.endsWithStop(it))
    }
  }
}
