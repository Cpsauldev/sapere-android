package com.cpsauldev.sapere.books

/** The official files of Pocket TTS, in the version that the app was tried with. */
private const val POCKET_ADDRESS =
    "https://huggingface.co/kyutai/pocket-tts-without-voice-cloning/resolve/0fc18535ef60b43603130f82832a2b6dbbe6b04b/languages/"

private const val PIPER_ADDRESS = "https://huggingface.co/rhasspy/piper-voices/resolve/b35e8d70c72a6e090b48d2886a80bce91d8a9593/"

/** Pokka reads many languages with the same files. This is the version that the app was tried with. */
private const val POKKA_ADDRESS = "https://huggingface.co/bgub/pokka/resolve/1d01f1defb43f71f35869675f0dd00be3a366ed1/pokka-mini-web/"

/** The accents of Spanish, as regions of a language. */
private const val SPAIN = "ES"
private const val LATIN_AMERICA = "419"

/** The languages that there are voices for. */
val VOICE_LANGUAGES = listOf("es", "en", "de", "fr")

/** The short code of a language, or null if a book doesn't tell which one it's in. */
fun voiceLanguage(code: String?): String? = when (val language = code?.substringBefore('-')?.substringBefore('_')?.lowercase()) {
    null, "", "und", "mul", "zxx" -> null
    "spa" -> "es"
    "eng" -> "en"
    "deu", "ger" -> "de"
    "fra", "fre" -> "fr"
    else -> language
}

/**
 * A file to download. The [path] is from the address of the model, and the
 * [checksum] is a SHA-256. If it [isIncluded], it's one of the app instead.
 */
class VoiceFile(val path: String, val size: Long, val checksum: String, val isIncluded: Boolean = false) {
    val name = path.substringAfterLast('/')
}

/**
 * Someone who reads. The [key] is what the core knows them by: a file, which is
 * only of this voice, or a number. The [volume] makes them all as loud. The
 * [region] is the one of the accent, if the language has voices with several.
 */
class Voice(val id: String, val name: String, val key: String, val volume: Float, val file: VoiceFile? = null, val region: String? = null)

/** What several voices need. The person only sees the voices. */
class VoiceModel(
    val id: String,
    val language: String,
    val address: String,
    /** For all of the voices. The first one is the model itself. */
    val files: List<VoiceFile>,
    val voices: List<Voice>,
)

private class PocketVoice(val name: String, val volume: Float, val file: VoiceFile, val region: String? = null)

private fun pocket(language: String, folder: String, model: VoiceFile, pieces: VoiceFile, vararg voices: PocketVoice) = VoiceModel(
    "pocket-$language", language, "$POCKET_ADDRESS$folder/", listOf(model, pieces),
    voices.map { Voice("pocket-$language-${it.file.name.substringBefore('.')}", it.name, it.file.name, it.volume, it.file, it.region) },
)

private fun piper(name: String, size: Long, checksum: String, detailsSize: Long, detailsChecksum: String, vararg voices: Pair<String, Float>): VoiceModel {
    val (place, dataset, quality) = name.split('-')
    val (language, country) = place.split('_')
    val folder = "$language/$place/$dataset/$quality"
    return VoiceModel(
        "piper-$name", language, PIPER_ADDRESS,
        listOf(VoiceFile("$folder/$name.onnx", size, checksum), VoiceFile("$folder/$name.onnx.json", detailsSize, detailsChecksum)),
        voices.mapIndexed { number, (label, volume) ->
            Voice("piper-$name-$number", label, "$number", volume, region = country.takeIf { it == SPAIN })
        },
    )
}

private fun pokkaVoice(language: String, name: String, volume: Float, size: Long, checksum: String, region: String?): Voice {
    val file = VoiceFile("voices/${name.lowercase()}.safetensors", size, checksum, isIncluded = true)
    return Voice("pokka-$language-${name.lowercase()}", name, file.name, volume, file, region)
}

/** The first ones, because they read books with the best intonation. */
private val POKKA = VoiceModel(
    "pokka", "es", POKKA_ADDRESS,
    listOf(
        VoiceFile("model.safetensors", 131_976_892, "647b5af7b272f89126df65df1a14357ea8bb700e1f035920a89a11964a8d5c4b"),
        VoiceFile("tokenizer-v5.json", 961_201, "631b948cc618319785a833f1d210b2d4c4278e7a2690cc0d559578e771036b46"),
    ),
    listOf(
        pokkaVoice("es", "Julia", 1.25f, 12_376, "1262c929de5f70c5de320d2c40bb8bc1b4b6d0968f3f6b873303276d79c6989c", SPAIN),
        pokkaVoice("es", "Teresa", 1.52f, 12_504, "e98b2f2787067f916f5c7f85c1fa31ac9107331069acda21c744c7fabef8c3d3", SPAIN),
        pokkaVoice("es", "Nuria", 1.46f, 9_048, "8bfc7818b727fcd95c5c152137ff5cca87f41c0d6e746002b288c4122b108d9e", SPAIN),
    ),
)

private val POCKET = listOf(
    pocket(
        "es", "spanish",
        VoiceFile("model.safetensors", 219_029_196, "c4988ff376692f2ab1e85b17350755b08f16e49c0b5f0de8b271efa9abd71de7"),
        VoiceFile("tokenizer.json", 246_610, "9ade09bbdc64ab2b59952b90773fa0890b780ece4fd5aef0d36a00c6ad5f0531"),
        PocketVoice("Carmen", 0.97f, VoiceFile("voices/carmen.safetensors", 1_820_464, "58933141e64ee274f38380ec31fa2f9910b298271c90b7aa0ab83ce2c4b429ba", isIncluded = true), SPAIN),
        PocketVoice("Charles", 1.93f, VoiceFile("embeddings/charles.safetensors", 6_195_000, "e3571dae96c2a1fdac148a1c474ae48f4b1fcd696dabbaa753d64514c294ef3c"), SPAIN),
        PocketVoice("Daan", 1.62f, VoiceFile("embeddings/daan.safetensors", 3_884_848, "230535e6bd094a3c13fac333642f6b9369512443fb3b8b646c8925f1ca920547"), SPAIN),
        PocketVoice("Lola", 1.49f, VoiceFile("embeddings/lola.safetensors", 5_457_720, "967b8f08639345ff5ad1a912a5542fe421518c3f80b87d52078c6726348ab1e7"), LATIN_AMERICA),
        PocketVoice("Vera", 1.41f, VoiceFile("embeddings/vera.safetensors", 6_686_520, "5c6000c09ee493cd14d84051c5e6f09ce0afd5907d9b79ff840d00636c335a56"), LATIN_AMERICA),
        PocketVoice("Marius", 1.69f, VoiceFile("embeddings/marius.safetensors", 6_244_152, "9f5efb293cb02ffe40e8ae8e54633a30c5cc00dd67081d0031d4358131c48b1e"), LATIN_AMERICA),
    ),
    pocket(
        "en", "english",
        VoiceFile("model.safetensors", 219_029_196, "4c56cbd171c63e8a26ea61f5d48b8a0cd8f3c51f4652c0ab9a19bfcced8c931d"),
        VoiceFile("tokenizer.json", 245_020, "f498428e1eafee50492f7be13dc9bfafcfc12e508cd0eb1b01c92ecd5d8c6687"),
        PocketVoice("Alba", 0.82f, VoiceFile("embeddings/alba.safetensors", 6_244_152, "5850f417028fb2bf6de31e5e395e56ee7a21ac0e52ef31aebd4a6a2847d72e9c")),
        PocketVoice("Vera", 1.09f, VoiceFile("embeddings/vera.safetensors", 6_686_520, "fe136ebb9c88b65803e73ab8fc04fcc7faaa5aa790559bdab3d2382826eea44a")),
        PocketVoice("Marius", 2.25f, VoiceFile("embeddings/marius.safetensors", 6_244_152, "05621a1fa88bfe110063dd6fd206d0262891e374a36a04edc309317e961f14c9")),
        PocketVoice("Peter", 3.07f, VoiceFile("embeddings/peter_yearsley.safetensors", 3_639_088, "f0eb3f23bb8e2ce5203a27ee4369ebeba07eda564cecebd84ccbdb4d9507cbca")),
    ),
    pocket(
        "de", "german",
        VoiceFile("model.safetensors", 219_029_196, "9fe42605604832349e3f495177bde56b77ae8fee73b2ed4b63236092ccde7621"),
        VoiceFile("tokenizer.json", 245_966, "2d77849811e3d1b6ae80e5b11b203f57e1847901104d8a0573b34f46f8dddb53"),
        PocketVoice("Jürgen", 2.76f, VoiceFile("embeddings/juergen.safetensors", 6_096_696, "65104a25b2aa797c50b2cee555cb75deb6abba10169168b95857227a054126d1")),
        PocketVoice("Alba", 0.75f, VoiceFile("embeddings/alba.safetensors", 6_244_152, "e34da39d613abe74a8a255426c816738372f085a83604c0c441845d7ae6c8192")),
        PocketVoice("Vera", 1.01f, VoiceFile("embeddings/vera.safetensors", 6_686_520, "b3e44170a5a4fa97ecdabaac23706cc06e03bd3e9c0492b2aa43582c6cdc18cc")),
        PocketVoice("Marius", 1.76f, VoiceFile("embeddings/marius.safetensors", 6_244_152, "1919d2fed89aa8f894753569fe15079f20abc4c9859ed9da889c8b282b244449")),
    ),
    pocket(
        "fr", "french",
        VoiceFile("model.safetensors", 219_029_196, "56366cfed6c25bfcd3bf4c61e66e06efaf52e78a5d06e1dcade1c588495bc699"),
        VoiceFile("tokenizer.json", 246_403, "6211acffe9cb95172f71f0051f18e26ea305b2b32ea00b331ee976551c70887f"),
        PocketVoice("Estelle", 0.86f, VoiceFile("embeddings/estelle.safetensors", 7_571_256, "d9efd55657f74ba9483caec23f9fd1d155e121b058feef86af3760d54ea8aa15")),
        PocketVoice("Vera", 0.92f, VoiceFile("embeddings/vera.safetensors", 6_686_520, "dca0db2aa7d5e63dab39a1826f7a4833b6852057eebb1ce21f4cd0945dce9870")),
        PocketVoice("Charles", 1.0f, VoiceFile("embeddings/charles.safetensors", 6_195_000, "956942f32745023f512ca99a45514648c8bbf4a4edc5bb5fdcb7c1a5dd5fbf97")),
        PocketVoice("Peter", 2.59f, VoiceFile("embeddings/peter_yearsley.safetensors", 3_639_088, "ecd54a21b65e9d94964756421b0b2d2742be3075409aeb52806da2ea15b90880")),
    ),
)

private val PIPER = listOf(
    piper(
        "es_ES-sharvard-medium",
        76_753_841, "234dc4cf0fdb53ccb76b9b2c4d7ef1330364762674c1b78c1b62d8608c528a54",
        6_160, "c3d92a576c2fb5ac5120c9feeb6dd09e6577a564e20c75b91981ee1ceb441a90",
        "Hugo" to 1.34f, "Marta" to 0.89f,
    ),
    piper(
        "en_US-kristin-medium",
        63_531_379, "5849957f929cbf720c258f8458692d6103fff2f0e3d3b19c8259474bb06a18d4",
        4_968, "5681426d4aead22195de70531eeeeddb46493cfaffc5764b2ea3db73428b651c",
        "Kristin" to 1.28f,
    ),
    piper(
        "en_US-norman-medium",
        63_531_379, "b9739443232a80a59c7d18810dd856899bf16a7964725f5ab81ea49b1351cb71",
        4_968, "6c2db7f558a4a8deb9fe822583c1c5105f6c4e834dd0f9de8ad17a888ee9fe1d",
        "Norman" to 1.4f,
    ),
    piper(
        "en_GB-cori-medium",
        63_221_984, "2e0a55e140de672aa19b182602b407607bd2e6c35fc6020c0b1516053c02e995",
        6_354, "7204f5ead17759278419129290e51ebb414f09f7ac6cd0e567532592956bbbac",
        "Cori" to 1.43f,
    ),
    piper(
        "de_DE-thorsten-medium",
        63_221_984, "fd270eb3d1ebf91d763f8a0f949b1b1bebdfefaea18c3aaf8577dd34536e064f",
        6_455, "e5bb7410dcbbcc0be6f4544f6bc66612b315ab5cb3099ec44bb46d860bc7cca9",
        "Thorsten" to 1.47f,
    ),
    piper(
        "fr_FR-siwis-medium",
        63_221_984, "b1d946fd68d0347155fa59bce0a018924abbef3c1561181db45ca463d83963ef",
        6_369, "3b3efdbcdcae930c40d8255527170ec5c87bf05e510b67f53d75fd028df40f43",
        "Élise" to 1.26f,
    ),
    piper(
        "fr_FR-upmc-medium",
        76_753_841, "5fb1f33170653efe62f5d209d7c89743c5402e24e6010cb0b66cd39ec836e315",
        6_307, "ee6df9a4ee72b042c0f8dc666bf3045c8a0c126c71b7bc5e45d2c61bcbdf8954",
        "Jessica" to 1.44f, "Pierre" to 1.28f,
    ),
)

val VOICE_MODELS = listOf(POKKA) + POCKET + PIPER
