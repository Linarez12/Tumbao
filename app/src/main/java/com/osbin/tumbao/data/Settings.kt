package com.osbin.tumbao.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) { System("Sistema"), Light("Claro"), Dark("Oscuro") }

/** Colores de acento. MONO = blanco en oscuro / negro en claro (como Mochy). */
enum class Accent(val label: String, val argb: Long) {
    Mono("Clásico", 0),
    Rosa("Rosa", 0xFFFF5C8A),
    Lila("Lila", 0xFFA98BFF),
    Azul("Azul", 0xFF4D8DFF),
    Cian("Cian", 0xFF2EC4D6),
    Verde("Verde", 0xFF34C759),
    Amarillo("Amarillo", 0xFFFFC53D),
    Naranja("Naranja", 0xFFFF8A3D),
    Rojo("Rojo", 0xFFFF4D4D),
}

enum class PlayerBackground(val label: String) { Art("Color de la portada"), Blur("Portada difuminada"), Video("Video de la canción"), Plain("Liso (negro/blanco)") }

enum class HomeSection(val label: String) {
    Hero("Destacado"), Recent("Escuchado recientemente"), Mix("Para ti"), Because("Porque escuchas…"),
    Playlists("Tus playlists"), Trending("Tendencias en Guatemala"), Artists("Artistas del momento"),
    Hits("Lo más popular"), MostPlayed("Lo más escuchado"),
}

enum class StartTab(val label: String) { Home("Inicio"), Search("Buscar"), Library("Biblioteca") }

/** Ajustes globales del teléfono (iguales para todos los perfiles). */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val old = context.getSharedPreferences("library", Context.MODE_PRIVATE) // ajustes de la 0.3

    private inline fun <reified E : Enum<E>> enumPref(key: String, def: E): MutableStateFlow<E> =
        MutableStateFlow(runCatching { enumValueOf<E>(p.getString(key, null) ?: def.name) }.getOrDefault(def))

    private fun <E : Enum<E>> set(flow: MutableStateFlow<E>, key: String, v: E) { flow.value = v; p.edit().putString(key, v.name).apply() }
    private fun set(flow: MutableStateFlow<Boolean>, key: String, v: Boolean) { flow.value = v; p.edit().putBoolean(key, v).apply() }

    // ---- Apariencia ----
    private val _theme = enumPref("theme", ThemeMode.System)
    val theme: StateFlow<ThemeMode> = _theme.asStateFlow()
    fun setTheme(v: ThemeMode) = set(_theme, "theme", v)

    private val _pureBlack = MutableStateFlow(p.getBoolean("pure_black", true))
    val pureBlack: StateFlow<Boolean> = _pureBlack.asStateFlow()
    fun setPureBlack(v: Boolean) = set(_pureBlack, "pure_black", v)

    private val _accent = enumPref("accent", Accent.Mono)
    val accent: StateFlow<Accent> = _accent.asStateFlow()
    fun setAccent(v: Accent) = set(_accent, "accent", v)

    private val _dynamic = MutableStateFlow(p.getBoolean("dynamic_color", false))
    val dynamicColor: StateFlow<Boolean> = _dynamic.asStateFlow()
    fun setDynamicColor(v: Boolean) = set(_dynamic, "dynamic_color", v)

    private val _playerBg = enumPref("player_bg", PlayerBackground.Art)
    val playerBackground: StateFlow<PlayerBackground> = _playerBg.asStateFlow()
    fun setPlayerBackground(v: PlayerBackground) = set(_playerBg, "player_bg", v)

    private val _corner = MutableStateFlow(p.getInt("art_corner", 16))
    val artCorner: StateFlow<Int> = _corner.asStateFlow()
    fun setArtCorner(v: Int) { _corner.value = v; p.edit().putInt("art_corner", v).apply() }

    private val _startTab = enumPref("start_tab", StartTab.Home)
    val startTab: StateFlow<StartTab> = _startTab.asStateFlow()
    fun setStartTab(v: StartTab) = set(_startTab, "start_tab", v)

    private val _hidden = MutableStateFlow(p.getStringSet("home_hidden", emptySet())!!.toSet())
    val hiddenSections: StateFlow<Set<String>> = _hidden.asStateFlow()
    fun toggleSection(s: HomeSection) {
        val n = if (s.name in _hidden.value) _hidden.value - s.name else _hidden.value + s.name
        _hidden.value = n; p.edit().putStringSet("home_hidden", n).apply()
    }

    private val _lyricsSize = MutableStateFlow(p.getInt("lyrics_size", 30))
    val lyricsSize: StateFlow<Int> = _lyricsSize.asStateFlow()
    fun setLyricsSize(v: Int) { _lyricsSize.value = v; p.edit().putInt("lyrics_size", v).apply() }

    // ---- Tumbi (mascota) ----
    private val _mascot = MutableStateFlow(p.getBoolean("mascot", true))
    val mascot: StateFlow<Boolean> = _mascot.asStateFlow()
    fun setMascot(v: Boolean) = set(_mascot, "mascot", v)

    private val _mascotRecs = MutableStateFlow(p.getBoolean("mascot_recs", true))
    val mascotRecs: StateFlow<Boolean> = _mascotRecs.asStateFlow()
    fun setMascotRecs(v: Boolean) = set(_mascotRecs, "mascot_recs", v)

    // ---- Reproducción (vienen de la 0.3) ----
    private val _autoplay = MutableStateFlow(p.getBoolean("autoplay", old.getBoolean("autoplay", true)))
    val autoplay: StateFlow<Boolean> = _autoplay.asStateFlow()
    fun setAutoplay(v: Boolean) = set(_autoplay, "autoplay", v)

    private val _engine = MutableStateFlow(
        runCatching { Engine.valueOf(p.getString("engine", null) ?: old.getString("engine", "Auto")!!) }.getOrDefault(Engine.Auto)
    )
    val engine: StateFlow<Engine> = _engine.asStateFlow()
    fun setEngine(v: Engine) = set(_engine, "engine", v)

    private val _dataSaver = MutableStateFlow(p.getBoolean("data_saver", old.getBoolean("data_saver", false)))
    val dataSaver: StateFlow<Boolean> = _dataSaver.asStateFlow()
    fun setDataSaver(v: Boolean) = set(_dataSaver, "data_saver", v)

    // ---- Audio (0.6) ----
    private fun fl(key: String, def: Float) = MutableStateFlow(p.getFloat(key, def))
    private fun setF(flow: MutableStateFlow<Float>, key: String, v: Float) { flow.value = v; p.edit().putFloat(key, v).apply() }
    private fun setI(flow: MutableStateFlow<Int>, key: String, v: Int) { flow.value = v; p.edit().putInt(key, v).apply() }

    private val _speed = fl("speed", 1f); val speed: StateFlow<Float> = _speed.asStateFlow()
    fun setSpeed(v: Float) = setF(_speed, "speed", v)
    private val _pitch = fl("pitch", 1f); val pitch: StateFlow<Float> = _pitch.asStateFlow()
    fun setPitch(v: Float) = setF(_pitch, "pitch", v)

    private val _skipSilence = MutableStateFlow(p.getBoolean("skip_silence", false))
    val skipSilence: StateFlow<Boolean> = _skipSilence.asStateFlow()
    fun setSkipSilence(v: Boolean) = set(_skipSilence, "skip_silence", v)

    private val _normalize = MutableStateFlow(p.getBoolean("normalize", false))
    val normalize: StateFlow<Boolean> = _normalize.asStateFlow()
    fun setNormalize(v: Boolean) = set(_normalize, "normalize", v)

    private val _sponsor = MutableStateFlow(p.getBoolean("sponsorblock", true))
    /** Saltar partes que no son música (intros habladas, outros) con SponsorBlock. */
    val sponsorBlock: StateFlow<Boolean> = _sponsor.asStateFlow()
    fun setSponsorBlock(v: Boolean) = set(_sponsor, "sponsorblock", v)

    private val _eqOn = MutableStateFlow(p.getBoolean("eq_on", false))
    val eqEnabled: StateFlow<Boolean> = _eqOn.asStateFlow()
    fun setEqEnabled(v: Boolean) = set(_eqOn, "eq_on", v)
    /** Niveles por banda en milibeles, "-300,0,200,…". Vacío = plano. */
    private val _eqLevels = MutableStateFlow(p.getString("eq_levels", "")!!)
    val eqLevels: StateFlow<String> = _eqLevels.asStateFlow()
    fun setEqLevels(v: String) { _eqLevels.value = v; p.edit().putString("eq_levels", v).apply() }
    private val _eqPreset = MutableStateFlow(p.getString("eq_preset", "Plano")!!)
    val eqPreset: StateFlow<String> = _eqPreset.asStateFlow()
    fun setEqPreset(v: String) { _eqPreset.value = v; p.edit().putString("eq_preset", v).apply() }
    private val _bass = MutableStateFlow(p.getInt("bass", 0)); val bass: StateFlow<Int> = _bass.asStateFlow()
    fun setBass(v: Int) = setI(_bass, "bass", v)

    /** Caché de canciones escuchadas (MB). Se aplica al reiniciar la app. */
    private val _cacheMb = MutableStateFlow(p.getInt("cache_mb", 512)); val cacheMb: StateFlow<Int> = _cacheMb.asStateFlow()
    fun setCacheMb(v: Int) = setI(_cacheMb, "cache_mb", v)

    private val _translate = MutableStateFlow(p.getBoolean("lyrics_translate", false))
    val lyricsTranslate: StateFlow<Boolean> = _translate.asStateFlow()
    fun setLyricsTranslate(v: Boolean) = set(_translate, "lyrics_translate", v)

    private val _lyricsLang = MutableStateFlow(p.getString("lyrics_lang", "es")!!)
    val lyricsLang: StateFlow<String> = _lyricsLang.asStateFlow()
    fun setLyricsLang(v: String) { _lyricsLang.value = v; p.edit().putString("lyrics_lang", v).apply() }
    private val _roman = MutableStateFlow(p.getBoolean("lyrics_roman", true))
    /** Mostrar pronunciación (romanización) en letras de coreano, japonés, ruso… */
    val lyricsRomanize: StateFlow<Boolean> = _roman.asStateFlow()
    fun setLyricsRomanize(v: Boolean) = set(_roman, "lyrics_roman", v)
    private val _karaoke = MutableStateFlow(p.getBoolean("lyrics_karaoke", true))
    /** Relleno palabra por palabra en la línea que suena. */
    val lyricsKaraoke: StateFlow<Boolean> = _karaoke.asStateFlow()
    fun setLyricsKaraoke(v: Boolean) = set(_karaoke, "lyrics_karaoke", v)

    // ---- Transiciones y video (0.7) ----
    private val _fade = MutableStateFlow(p.getInt("crossfade_s", 0))
    /** Segundos de fundido entre canciones (0 = apagado). */
    val crossfade: StateFlow<Int> = _fade.asStateFlow()
    fun setCrossfade(v: Int) { _fade.value = v; p.edit().putInt("crossfade_s", v).apply() }
    private val _videoQ = MutableStateFlow(p.getInt("video_q", 720))
    val videoQuality: StateFlow<Int> = _videoQ.asStateFlow()
    fun setVideoQuality(v: Int) { _videoQ.value = v; p.edit().putInt("video_q", v).apply() }

    private val _quality = MutableStateFlow(runCatching { AudioQuality.valueOf(p.getString("audio_quality", "Auto")!!) }.getOrDefault(AudioQuality.Auto))
    val audioQuality: StateFlow<AudioQuality> = _quality.asStateFlow()
    fun setAudioQuality(v: AudioQuality) { _quality.value = v; p.edit().putString("audio_quality", v.name).apply() }

    // ---- 0.9: comportamiento como Mochy / Metrolist ----
    private fun flag(key: String, def: Boolean) = MutableStateFlow(p.getBoolean(key, def))
    private val _keepPlaying = flag("keep_playing", true); val keepPlaying: StateFlow<Boolean> = _keepPlaying.asStateFlow()
    fun setKeepPlaying(v: Boolean) = set(_keepPlaying, "keep_playing", v)
    private val _resumeConnect = flag("resume_connect", true); val resumeOnConnect: StateFlow<Boolean> = _resumeConnect.asStateFlow()
    fun setResumeOnConnect(v: Boolean) = set(_resumeConnect, "resume_connect", v)
    private val _pauseMute = flag("pause_mute", false); val pauseOnMute: StateFlow<Boolean> = _pauseMute.asStateFlow()
    fun setPauseOnMute(v: Boolean) = set(_pauseMute, "pause_mute", v)
    /** Seguir sonando aunque otra app (TikTok, Instagram…) ponga sonido. Las llamadas sí pausan. */
    private val _mix = flag("mix_others", true); val mixWithOthers: StateFlow<Boolean> = _mix.asStateFlow()
    fun setMixWithOthers(v: Boolean) = set(_mix, "mix_others", v)
    private val _skipErr = flag("skip_error", true); val skipOnError: StateFlow<Boolean> = _skipErr.asStateFlow()
    fun setSkipOnError(v: Boolean) = set(_skipErr, "skip_error", v)
    private val _songColor = flag("song_color", false); val songColor: StateFlow<Boolean> = _songColor.asStateFlow()
    fun setSongColor(v: Boolean) = set(_songColor, "song_color", v)
    private val _glow = flag("lyrics_glow", true); val lyricsGlow: StateFlow<Boolean> = _glow.asStateFlow()
    fun setLyricsGlow(v: Boolean) = set(_glow, "lyrics_glow", v)
    private val _miniSwipe = flag("mini_swipe", true); val miniSwipe: StateFlow<Boolean> = _miniSwipe.asStateFlow()
    fun setMiniSwipe(v: Boolean) = set(_miniSwipe, "mini_swipe", v)
    private val _pauseSearch = flag("pause_search_history", false); val pauseSearchHistory: StateFlow<Boolean> = _pauseSearch.asStateFlow()
    fun setPauseSearchHistory(v: Boolean) = set(_pauseSearch, "pause_search_history", v)

    /** Búsquedas recientes (las últimas 15). */
    private val _searches = MutableStateFlow(p.getString("search_history", "")!!.split("\n").filter { it.isNotBlank() })
    val searchHistory: StateFlow<List<String>> = _searches.asStateFlow()
    fun addSearch(q: String) {
        val t = q.trim(); if (t.length < 2 || _pauseSearch.value) return
        _searches.value = (listOf(t) + _searches.value.filterNot { it.equals(t, true) }).take(15)
        p.edit().putString("search_history", _searches.value.joinToString("\n")).apply()
    }
    fun removeSearch(q: String) { _searches.value = _searches.value - q; p.edit().putString("search_history", _searches.value.joinToString("\n")).apply() }
    fun clearSearches() { _searches.value = emptyList(); p.edit().remove("search_history").apply() }
}
