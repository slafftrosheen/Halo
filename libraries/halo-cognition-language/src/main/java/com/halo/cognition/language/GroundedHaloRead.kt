package com.halo.cognition.language

/** A live or saved state question that needs an existing Halo data owner. */
enum class GroundedHaloRead(internal val requests: Regex) {
    WEATHER(utterance(
        "(?:(?:what(?:['’]s| is) (?:the |today['’]s )?weather(?: like)?|(?:show|read|check|give me|tell me) (?:the |today['’]s )?(?:weather(?: forecast)?|forecast))(?: (?:today|tomorrow|right now|here))?|(?:today['’]s weather(?: forecast)?|weather(?: (?:today|tomorrow))?))",
        "какая (?:(?:сегодня|завтра) )?погода(?: сейчас| сегодня| завтра)?|(?:покажи|прочитай|проверь) прогноз погоды(?: на сегодня)?",
        "kādi (?:šodien |rīt )?ir laikapstākļi(?: šodien| rīt)?|parādi (?:šodienas )?laika prognozi",
        "jaka (?:jest )?(?:dziś |dzisiaj |jutro )?pogoda(?: dziś| dzisiaj| teraz| jutro)?|pokaż (?:dzisiejszą )?prognozę pogody",
    )),
    NOTIFICATIONS(utterance(
        "what notifications did i miss|do i have (?:any )?(?:new|unread) notifications|(?:read|show|check|summari[sz]e) (?:my |the )?(?:new |recent |missed )?notifications(?: aloud)?",
        "какие уведомления я пропустил[аи]?|(?:прочитай|покажи|перечисли) (?:мои |новые |пропущенные )?уведомления",
        "kādus paziņojumus es palaidu garām|(?:izlasi|parādi) (?:manus |jaunos |nokavētos )?paziņojumus",
        "jakie powiadomienia (?:przegapiłem|przegapiłam)|(?:przeczytaj|pokaż) (?:moje |nowe |przegapione )?powiadomienia",
    )),
    ORGANIZER(utterance(
        "(?:what(?:['’]s| is)|when is) my next (?:reminder|appointment|event|meeting)|(?:show|list|read) (?:my )?upcoming (?:reminders|appointments|events|meetings)",
        "(?:какое|когда) (?:мо[её] )?следующее напоминание|покажи (?:мои )?предстоящие (?:напоминания|события|встречи)",
        "kad ir mans nākamais atgādinājums|parādi (?:manus )?gaidāmos (?:atgādinājumus|notikumus)",
        "kiedy (?:jest )?moje następne przypomnienie|pokaż (?:moje )?nadchodzące (?:przypomnienia|wydarzenia|spotkania)",
    )),
    GLASSES_FILES(utterance(
        "how many (?:photos|videos|recordings|files) (?:are |do i have )?on (?:my |the )?(?:(?:heycyan|colmi|smart) )?glasses|(?:list|check) (?:my |the )?(?:photos|videos|recordings|files) (?:on|from) (?:my |the )?(?:(?:heycyan|colmi|smart) )?glasses",
        "сколько (?:фото|видео|записей|файлов) на (?:моих )?очках|перечисли (?:фото|видео|файлы) с (?:моих )?очков",
        "cik (?:fotoattēlu|video|failu) ir (?:manās )?brillēs|uzskaiti (?:fotoattēlus|video|failus) no (?:manām )?brillēm",
        "ile (?:zdjęć|filmów|plików) (?:mam |jest )?na (?:moich )?okularach|wymień (?:zdjęcia|filmy|pliki) z (?:moich )?okularów",
    )),
    STUDY(utterance(
        "how far am i in (?:my|the) (?:current |active )?lesson|(?:show|check) my (?:current )?(?:study|lesson) progress|what(?:['’]s| is) my (?:current )?(?:study|lesson) progress",
        "(?:покажи|проверь) мой прогресс (?:в уч[её]бе|в текущем уроке)",
        "parādi manu progresu (?:mācībās|pašreizējā nodarbībā)",
        "pokaż moje postępy (?:w nauce|w bieżącej lekcji)",
    )),
}

private fun utterance(vararg alternatives: String): Regex =
    Regex(alternatives.joinToString("|", "(?:", ")"), RegexOption.IGNORE_CASE)
