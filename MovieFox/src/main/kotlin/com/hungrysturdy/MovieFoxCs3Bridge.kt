package com.hungrysturdy

import android.content.Context
import android.os.Build
import android.util.Base64
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import dalvik.system.DexClassLoader
import dalvik.system.InMemoryDexClassLoader
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import kotlin.jvm.functions.Function1

/** Adapter for the exact user-supplied CS3 binaries. No downloaded executable code. */
internal object MovieFoxCs3Bridge {
    private var context: Context? = null
    private val loaders = ConcurrentHashMap<String, ClassLoader>()
    private val errors = ConcurrentHashMap<String, String>()
    private val hubInit = Mutex()
    @Volatile private var hubReady = false
    @Volatile private var hosts: List<ExtractorApi>? = null

    private val capturedModuleApis = ConcurrentHashMap<String, List<MainAPI>>()

    private fun readApiHolderLists(): List<List<*>> {
        val lists = mutableListOf<List<*>>(APIHolder.apis)
        runCatching {
            APIHolder::class.java.declaredFields.forEach { field ->
                runCatching {
                    field.isAccessible = true
                    val candidate = field.get(APIHolder) as? List<*>
                    if (candidate != null && lists.none { it === candidate }) {
                        lists.add(candidate)
                    }
                }
            }
        }
        return lists
    }

    private fun snapshotApiIdentities(): Set<Int> {
        val ids = HashSet<Int>()
        readApiHolderLists().forEach { list ->
            list.filterIsInstance<MainAPI>().forEach { ids.add(System.identityHashCode(it)) }
        }
        return ids
    }

    private fun removeFromListCompat(targetList: Any, toDrop: Set<MainAPI>) {
        if (toDrop.isEmpty()) return
        val cls = targetList.javaClass
        val removeAllMethod = cls.methods.firstOrNull {
            it.name == "removeAll" && it.parameterTypes.size == 1 &&
                Collection::class.java.isAssignableFrom(it.parameterTypes[0])
        }
        if (removeAllMethod != null && runCatching { removeAllMethod.invoke(targetList, toDrop) }.isSuccess) {
            return
        }
        val removeOneMethod = cls.methods.firstOrNull {
            it.name == "remove" && it.parameterTypes.size == 1
        }
        if (removeOneMethod != null) {
            toDrop.forEach { item ->
                runCatching { removeOneMethod.invoke(targetList, item) }
            }
        }
    }

    private fun removeMainApisFromHolder(toDrop: List<MainAPI>) {
        if (toDrop.isEmpty()) return
        val dropIds = toDrop.mapTo(HashSet()) { System.identityHashCode(it) }
        val removed = mutableListOf<MainAPI>()
        readApiHolderLists().forEach { list ->
            val stray = list.filterIsInstance<MainAPI>().filter {
                it !is MovieFoxProvider && System.identityHashCode(it) in dropIds
            }
            if (stray.isNotEmpty()) {
                removed.addAll(stray)
                removeFromListCompat(list, stray.toSet())
            }
        }
        runCatching {
            APIHolder::class.java.declaredFields.forEach { field ->
                if (MutableMap::class.java.isAssignableFrom(field.type)) {
                    field.isAccessible = true
                    @Suppress("UNCHECKED_CAST")
                    val apiMap = field.get(APIHolder) as? MutableMap<Any?, Any?>
                    if (apiMap != null) {
                        synchronized(apiMap) {
                            val keysToDrop = apiMap.entries
                                .filter { (it.value as? MainAPI)?.let { api -> api !is MovieFoxProvider && System.identityHashCode(api) in dropIds } == true }
                                .map { it.key }
                            keysToDrop.forEach { apiMap.remove(it) }
                        }
                    }
                }
            }
        }
        val removeMapping = APIHolder::class.java.methods.firstOrNull {
            it.name == "removePluginMapping" && it.parameterTypes.size == 1
        }
        removed.distinctBy { System.identityHashCode(it) }.forEach { stray ->
            runCatching { removeMapping?.invoke(APIHolder, stray) }
        }
    }

    private fun isDescendantOf(loader: ClassLoader?, root: ClassLoader?): Boolean {
        if (loader == null || root == null) return false
        var cur: ClassLoader? = loader
        while (cur != null) {
            if (cur === root) return true
            cur = cur.parent
        }
        return false
    }

    private fun purgeStrayBridgeApis() {
        runCatching {
            val bridgeLoader = MovieFoxCs3Bridge::class.java.classLoader
            val activeLoaders = loaders.values.toSet()
            val allApis = readApiHolderLists().flatMap { it.filterIsInstance<MainAPI>() }
            val movieFoxPluginName = allApis.firstOrNull { it is MovieFoxProvider }?.sourcePlugin
            val knownBundledNames = setOf(
                "4khdhub", "anivortex", "castle", "castletv", "cinevood", "cinevood mirror",
                "cinevood2", "hicine", "india4movies", "justplay", "kmmovies", "movieshunt",
                "netmovie", "play4u", "themoviesflix", "cinetv", "eclipsia", "eclipsiaimdb",
                "netnaija", "netnaija-box", "sonyliv", "hdplay4u", "movies4u", "animedubhindi",
                "movielinkbd", "uhdmovies", "moviebox", "movieboxnative", "streamplay", "streamhubone"
            )
            val stray = allApis.filter { api ->
                if (api is MovieFoxProvider) return@filter false
                val cl = api.javaClass.classLoader
                val srcName = api.sourcePlugin.orEmpty().trim()
                val apiNameLow = api.name.trim().lowercase()
                cl in activeLoaders ||
                    isDescendantOf(cl, bridgeLoader) ||
                    srcName.isBlank() ||
                    (!movieFoxPluginName.isNullOrBlank() && srcName == movieFoxPluginName) ||
                    srcName.contains("MovieFox", ignoreCase = true) ||
                    apiNameLow in knownBundledNames
            }
            removeMainApisFromHolder(stray)
        }
    }

    fun bind(ctx: Context) {
        context = ctx.applicationContext
        purgeStrayBridgeApis()
    }
    private data class ExternalSpec(
        val module: String,
        val className: String,
        val needsPrefs: Boolean,
        /** Exact mainUrl declared by the supplied CS3, kept fixed for this bridge. */
        val mainUrl: String
    )
    private val external = mapOf(
        "netnaija" to ExternalSpec("NetNaija", "com.netnaija.app.NetNaijaApp", true, "https://api3.aoneroom.com/"),
        "eclipsia" to ExternalSpec("Eclipsia", "com.eclipsia.EclipsiaProvider", false, "https://www.themoviedb.org/"),
        "uhdmovies" to ExternalSpec("UHDMovies", "com.phisher98.UHDmoviesProvider", false, "https://uhdmovies.my/"),
        "sonyliv" to ExternalSpec("SonyLIV", "com.cncverse.SonyLIV.SonyLIV", false, "https://sxcce.dpdns.org/"),
        "cinetv" to ExternalSpec("CineTV", "com.cncverse.CineTvProvider", false, "https://filmin.ajfysu.com/"),
        "moviebox" to ExternalSpec("MovieBoxLatest", "com.moviebox.MovieBoxProvider", false, "https://apig.inmoviebox.com/"),
        "play4u" to ExternalSpec("Play4u", "com.play4u.Play4uProvider", false, "https://play4u.org/"),
        "justplay" to ExternalSpec("JustPlay", "com.justplay.JustPlay", false, "https://www.themoviedb.org/"),
        "hicine" to ExternalSpec("HiCine", "com.hicine.HiCine", false, "https://hicine.help/"),
        "zeefliz4k" to ExternalSpec("ZeeFliz4k", "com.zeefliz4k.ZeeFliz4K", false, "https://zeefliz4k.cfd/"),
        "themoviesflix" to ExternalSpec("TheMovieFlix", "com.Movieflix.TheMoviesFlixProvider", false, "https://themoviesflix.garden/"),
        "netmovie" to ExternalSpec("NetMovie", "com.netmovie.NetMovieProvider", false, "https://pc.netmovie.site/"),
        "movieshunt" to ExternalSpec("MoviesHuntLatest", "com.hunt.MoviesHuntProvider", false, "https://movieshunt.living/"),
        "kmmovies" to ExternalSpec("KmMoviesLatest", "com.kmmovies.KMMovies", false, "https://kmmovies.baby/"),
        "india4movies" to ExternalSpec("India4MoviesLatest", "com.india.India4Movies", false, "https://go4.india4movies.click/"),
        "4khdhub" to ExternalSpec("FourKHDHubLatest", "com.fourkhdhub.FourKHDHubProvider", false, "https://4khdhub.one/"),
        "anivortex" to ExternalSpec("AniVortex", "com.AniVortex.AniVortexProvider", false, "https://api.anivortex.in/"),
        "cinevood" to ExternalSpec("CineVood", "com.cncverse.cinevood.CineVoodProvider", false, "https://cinevood.net/"),
        "cinevood2" to ExternalSpec("CineVood", "com.cncverse.cinevood.CineVood2Provider", false, "https://1cinevood.best/"),
        "castle" to ExternalSpec("Castle", "com.cncverse.CastleTvProvider", false, "https://castleapp.me/"),
        "hdplay4u" to ExternalSpec("HDPlay4u", "com.hdplay4u.HDPlay4uProvider", false, "https://hdplay4u.tv/"),
        "movies4u" to ExternalSpec("Movies4uLatest", "com.movies4u.Movies4uProvider", false, "https://new2.movies4u.garden/"),
        "animedubhindi" to ExternalSpec("AnimeDubHindi", "com.anime.AnimeDubHindiProvider", false, "https://www.animedubhindi.link/"),
        "movielinkbd" to ExternalSpec("MovieLinkBD", "com.cncverse.MovieLinkBDProvider", false, "https://movielinkbd.com/")
    )
    private val registryAliases = mapOf(
        "movieshunt" to "cs3_movieshunt",
        "kmmovies" to "cs3_kmmovies",
        "cinevood" to "cs3_cinevood"
    )

    fun hasProvider(key: String) = MovieFoxCs3Catalog.entries.any { it.key == key.lowercase() } || external.containsKey(key.lowercase())
    fun status(key: String): String = if (external.containsKey(key.lowercase())) {
        "external CS3/${external[key.lowercase()]!!.module}: ${errors[external[key.lowercase()]!!.module] ?: "bundled; device playback not verified"}"
    } else MovieFoxCs3Catalog.entries.filter { it.key == key }.joinToString("; ") {
        "${it.module}/${it.id}: ${errors[it.module + "/" + it.id] ?: errors[it.module] ?: "bundled; device playback not verified"}"
    }

    private fun report(key: String, error: Throwable) {
        val cause = if (error is InvocationTargetException) error.targetException else error
        if (cause is CancellationException) throw cause
        if (cause is VirtualMachineError || cause is ThreadDeath) throw cause
        // Avoid logging source URLs, cookies, or signed playback tokens.
        errors[key] = cause.javaClass.simpleName
        MovieFoxSettingsDialog.logParsing(key, "", "CS3_BACKEND", IllegalStateException(cause.javaClass.simpleName))
    }

    @Synchronized private fun loader(module: String): ClassLoader {
        loaders[module]?.let { return it }
        val ctx = checkNotNull(context) { "Plugin context not bound" }
        val chunks: List<String>
        val expected: String
        when (module) {
            "StreamPlay" -> { chunks = MovieFoxStreamPlayPayload.chunks(); expected = MovieFoxStreamPlayPayload.sha256 }
            "StreamHubOne" -> { chunks = MovieFoxStreamHubOnePayload.chunks(); expected = MovieFoxStreamHubOnePayload.sha256 }
            "NetNaija" -> { chunks = MovieFoxNetNaijaPayload.chunks(); expected = MovieFoxNetNaijaPayload.sha256 }
            "Eclipsia" -> { chunks = MovieFoxEclipsiaPayload.chunks(); expected = MovieFoxEclipsiaPayload.sha256 }
            "UHDMovies" -> { chunks = MovieFoxUHDMoviesPayload.chunks(); expected = MovieFoxUHDMoviesPayload.sha256 }
            "SonyLIV" -> { chunks = MovieFoxSonyLIVPayload.chunks(); expected = MovieFoxSonyLIVPayload.sha256 }
            "CineTV" -> { chunks = MovieFoxCineTVPayload.chunks(); expected = MovieFoxCineTVPayload.sha256 }
            "MovieBox" -> { chunks = MovieFoxMovieBoxPayload.chunks(); expected = MovieFoxMovieBoxPayload.sha256 }
            "Play4u", "JustPlay", "HiCine", "ZeeFliz4k", "TheMovieFlix", "NetMovie",
            "MoviesHunt", "KmMovies", "India4Movies", "FourKHDHub", "AniVortex", "CineVood", "Castle",
            "HDPlay4u", "MovieBoxLatest", "Movies4uLatest", "KmMoviesLatest", "India4MoviesLatest",
            "AnimeDubHindi", "FourKHDHubLatest", "MovieLinkBD", "MoviesHuntLatest" -> {
                chunks = MovieFoxAdditionalCs3Payload.chunks(module)
                expected = MovieFoxAdditionalCs3Payload.sha256(module)
            }
            else -> error("Unknown module")
        }
        val bytes = GZIPInputStream(Base64.decode(chunks.joinToString(""), Base64.DEFAULT).inputStream()).use { it.readBytes() }
        check(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } == expected) { "DEX integrity mismatch" }
        val parent = MovieFoxCs3Bridge::class.java.classLoader!!
        val loaded = if (Build.VERSION.SDK_INT >= 26) {
            InMemoryDexClassLoader(ByteBuffer.wrap(bytes), parent)
        } else {
            val folder = File(ctx.codeCacheDir, "moviefox-cs3").apply { mkdirs() }
            val dex = File(folder, "$module-$expected.dex")
            if (!dex.exists() || !dex.readBytes().contentEquals(bytes)) {
                if (dex.exists()) check(dex.delete())
                dex.outputStream().use { stream ->
                    check(dex.setReadOnly())
                    stream.write(bytes)
                }
            }
            DexClassLoader(dex.absolutePath, folder.absolutePath, null, parent)
        }
        loaders[module] = loaded
        // A few supplied CS3s initialise their API/resource context from the
        // plugin class rather than from the MainAPI constructor.  Invoke that
        // lifecycle hook when it exists; this is what makes the bundled
        // NetNaija/Eclipsia assets available without downloading anything.
        val pluginClassName = mapOf(
            "NetNaija" to "com.netnaija.app.NetNaijaAppPlugin",
            "Eclipsia" to "com.eclipsia.EclipsiaPlugin",
            "UHDMovies" to "com.phisher98.UHDmoviesProviderPlugin",
            "SonyLIV" to "com.cncverse.SonyLIV.SonyLIVPlugin",
            "CineTV" to "com.cncverse.CineTvPlugin",
            "MovieBox" to "com.MovieBox.MovieBoxProviderPlugin",
            "Play4u" to "com.play4u.Play4uPlugin",
            "JustPlay" to "com.justplay.JustPlayPlugin",
            "HiCine" to "com.hicine.HiCinePlugin",
            "ZeeFliz4k" to "com.zeefliz4k.ZeeFliz4KPlugin",
            "TheMovieFlix" to "com.Movieflix.TheMovieFlixplugin",
            "NetMovie" to "com.netmovie.NetMoviePlugin",
            "MoviesHunt" to "com.hunt.MoviesHuntPlugin",
            "KmMovies" to "com.kmmovies.KMMoviesPlugin",
            "India4Movies" to "com.india.India4MoviesPlugin",
            "FourKHDHub" to "com.fourkhdhub.FourKHDHubPlugin",
            "AniVortex" to "com.AniVortex.AniVortexPlugin",
            "CineVood" to "com.cncverse.cinevood.CineVoodPlugin",
            "Castle" to "com.cncverse.CastleTvProviderPlugin",
            "HDPlay4u" to "com.hdplay4u.HDPlay4uPlugin",
            "MovieBoxLatest" to "com.moviebox.MovieBoxNativePlugin",
            "Movies4uLatest" to "com.movies4u.Movies4uPlugin",
            "KmMoviesLatest" to "com.kmmovies.KMMoviesPlugin",
            "India4MoviesLatest" to "com.india.India4MoviesPlugin",
            "AnimeDubHindi" to "com.anime.AnimeDubHindiPlugin",
            "FourKHDHubLatest" to "com.fourkhdhub.FourKHDHubPlugin",
            "MovieLinkBD" to "com.cncverse.MovieLinkBDPlugin",
            "MoviesHuntLatest" to "com.hunt.MoviesHuntPlugin"
        )[module]
        if (pluginClassName != null) {
            val beforeIds = snapshotApiIdentities()
            try {
                val plugin = loaded.loadClass(pluginClassName).getConstructor().newInstance()
                val load = (plugin.javaClass.methods.asSequence() + plugin.javaClass.declaredMethods.asSequence())
                    .distinctBy { it.toGenericString() }
                    .firstOrNull { it.name == "load" && it.parameterTypes.size == 1 &&
                        Context::class.java.isAssignableFrom(it.parameterTypes[0]) }
                if (load != null) {
                    load.isAccessible = true
                    load.invoke(plugin, ctx)
                }
            } catch (_: Throwable) {
            } finally {
                val newlyRegistered = readApiHolderLists()
                    .flatMap { it.filterIsInstance<MainAPI>() }
                    .filter { api ->
                        api !is MovieFoxProvider && (
                            System.identityHashCode(api) !in beforeIds ||
                                api.javaClass.classLoader == loaded
                            )
                    }
                    .distinctBy { System.identityHashCode(it) }
                if (newlyRegistered.isNotEmpty()) {
                    capturedModuleApis[module] = newlyRegistered
                    removeMainApisFromHolder(newlyRegistered)
                }
            }
        }
        if (module == "StreamPlay") {
            // These initializers are optional across StreamPlay builds.  Older
            // CS3s expose Miruro/XDCloudflare as Kotlin `internal` methods (or
            // omit them entirely), so a strict getMethod() made a harmless
            // schema difference look like a provider failure in diagnostics.
            for ((name, method) in listOf("Miruro" to "setContext", "XDCloudflare" to "setContext",
                "EnmaDecryptor" to "setContext", "StreamPlayExtractor" to "initAtlanticContext")) {
                runCatching {
                    val cls = loaded.loadClass("com.phisher98.$name")
                    val initializer = (cls.methods.asSequence() + cls.declaredMethods.asSequence())
                        .distinctBy { it.toGenericString() }
                        .firstOrNull { it.name == method && it.parameterTypes.size == 1 &&
                            Context::class.java.isAssignableFrom(it.parameterTypes[0]) }
                        ?: return@runCatching
                    initializer.isAccessible = true
                    val receiver = runCatching { cls.getField("INSTANCE").get(null) }.getOrNull()
                    initializer.invoke(if (java.lang.reflect.Modifier.isStatic(initializer.modifiers)) null else receiver, ctx)
                }
            }
        }
        return loaded
    }

    private fun getter(instance: Any, name: String): Any? = instance.javaClass.getMethod(name).invoke(instance)
    private suspend fun initializeHub(cl: ClassLoader) = hubInit.withLock {
        if (!hubReady) {
            val method = cl.loadClass("com.hindi.providers.ApiKt").methods.single { it.name == "init" && it.parameterTypes.size == 1 }
            suspendCoroutineUninterceptedOrReturn<Any?> { continuation -> method.invoke(null, continuation) }
            hubReady = true
        }
    }

    data class Request(
        val title: String, val tmdb: Int?, val imdb: String?, val tv: Boolean,
        val season: Int?, val episode: Int?, val year: Int?, val originalTitle: String,
        val anime: Boolean, val bollywood: Boolean, val asian: Boolean, val cartoon: Boolean,
        val mal: Int? = null, val anilist: Int? = null, val date: String? = null
    ) {
        companion object {
            fun from(meta: JSONObject, title: String, tmdb: Int?, imdb: String, tv: Boolean, season: Int, episode: Int, animeHint: Boolean): Request {
                val lang = meta.optString("original_language")
                val genres = meta.optJSONArray("genres")
                val animation = genres != null && (0 until genres.length()).any { genres.optJSONObject(it)?.optInt("id") == 16 }
                val anime = animeHint || (animation && lang == "ja")
                val date = meta.optString(if (tv) "first_air_date" else "release_date")
                return Request(title, tmdb, imdb.takeIf { it.startsWith("tt") }
                    ?: meta.optJSONObject("external_ids")?.optString("imdb_id")?.takeIf { it.startsWith("tt") },
                    tv, season.takeIf { tv }, episode.takeIf { tv }, date.take(4).toIntOrNull(),
                    meta.optString(if (tv) "original_name" else "original_title").ifBlank { title },
                    anime, lang in setOf("hi", "ta", "te", "ml", "kn", "bn", "mr"),
                    lang in setOf("ja", "ko", "zh", "th"), animation && !anime,
                    date = date.takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) })
            }
        }
    }

    private fun playData(cl: ClassLoader, r: Request): Any = cl.loadClass("com.phisher98.StreamPlay\$LinkData")
        .constructors.single { it.parameterTypes.size == 26 }.newInstance(
            r.tmdb, r.imdb, null, if (r.tv) "tv" else "movie", r.season, r.episode, null,
            r.anilist?.toString(), r.mal?.toString(), r.title, r.year, r.originalTitle, r.anime,
            r.year, null, null, r.originalTitle, r.date, r.date, r.asian, r.bollywood, r.cartoon,
            r.title, r.title, false, !r.tv)

    private fun hubData(cl: ClassLoader, r: Request): Any = cl.loadClass("com.hindi.providers.AllLoadLinksData")
        .constructors.single { it.parameterTypes.size == 20 }.newInstance(
            r.title, r.imdb, r.tmdb, if (r.tv) "tv" else "movie", r.anilist, r.mal, null,
            r.year, r.year, r.season, r.episode, r.anime, r.bollywood, r.asian, r.cartoon,
            r.originalTitle, r.title, r.season, r.episode, r.year)

    private suspend fun invokeSuspend(method: Method, receiver: Any?, args: List<Any?>): Any? =
        suspendCoroutineUninterceptedOrReturn { continuation ->
            method.isAccessible = true
            method.invoke(receiver, *(args + continuation).toTypedArray())
        }

    private fun property(instance: Any?, name: String): Any? = instance?.let {
        runCatching { it.javaClass.getMethod(name).invoke(it) }.getOrNull()
    }

    /** Pin an external provider to its original CS3 mainUrl. */
    private fun forceMainUrl(instance: Any, mainUrl: String) {
        runCatching {
            val setter = (instance.javaClass.methods.asSequence() + instance.javaClass.declaredMethods.asSequence())
                .distinctBy { it.toGenericString() }
                .firstOrNull { it.name == "setMainUrl" && it.parameterTypes.size == 1 &&
                    it.parameterTypes[0] == String::class.java }
            setter?.apply { isAccessible = true }?.invoke(instance, mainUrl)
        }
    }

    private fun firstResult(value: Any?): Any? = when (value) {
        is Iterable<*> -> value.firstOrNull()
        is Array<*> -> value.firstOrNull()
        else -> value
    }

    /**
     * Run a normal MainAPI contained in a supplied CS3. This keeps the original
     * search/load/loadLinks implementation intact while adapting its callbacks
     * to MovieFox. It intentionally uses title search instead of inventing a
     * provider URL, so signed APIs and per-provider tokens remain inside the DEX.
     */
    private suspend fun loadExternal(
        key: String, request: Request, subtitle: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val spec = external[key.lowercase()] ?: return
        try {
            val completed = withTimeoutOrNull(30_000L) {
                val cl = loader(spec.module)
                val type = cl.loadClass(spec.className)
                val ctx = checkNotNull(context) { "Plugin context not bound" }
                // CNCVerse providers keep their Android context on a Kotlin
                // Companion (SonyLIV is the important case).  The synthetic
                // Java setter is not visible as a normal static method, so
                // bind the singleton reflectively before constructing it.
                runCatching {
                    val owners = buildList<Pair<Class<*>, Any?>> {
                        add(type to null)
                        type.declaredFields.filter { it.name in setOf("Companion", "INSTANCE") }
                            .forEach { field -> runCatching { add(field.type to field.apply { isAccessible = true }.get(null)) } }
                    }
                    owners.forEach { (owner, receiver) ->
                        val setter = (owner.methods.asSequence() + owner.declaredMethods.asSequence())
                            .firstOrNull { it.name == "setContext" && it.parameterTypes.size == 1 &&
                                Context::class.java.isAssignableFrom(it.parameterTypes[0]) }
                        if (setter != null) {
                            setter.isAccessible = true
                            setter.invoke(if (java.lang.reflect.Modifier.isStatic(setter.modifiers)) null else receiver, ctx)
                        }
                    }
                }
                val primaryInstance = if (spec.needsPrefs) {
                    val prefsName = if (key.equals("moviebox", true)) "MovieBox" else "NetNaijaApp"
                    val prefs = ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                    type.constructors.firstOrNull { it.parameterTypes.size == 1 }
                        ?.newInstance(prefs) ?: type.getConstructor().newInstance()
                } else type.getConstructor().newInstance()
                forceMainUrl(primaryInstance, spec.mainUrl)

                val extraInstances = capturedModuleApis[spec.module].orEmpty()
                    .filter { it.javaClass.name != spec.className }
                val instancesToTry = listOf(primaryInstance) + extraInstances

                val subtitleCallback = object : Function1<Any?, Any?> {
                    override fun invoke(value: Any?): Any? {
                        if (value is SubtitleFile) subtitle(value)
                        return Unit
                    }
                }
                var emittedAny = false
                val linkCallback = object : Function1<Any?, Any?> {
                    override fun invoke(value: Any?): Any? {
                        if (value is ExtractorLink && isUsablePlaybackCandidate(value)) {
                            emittedAny = true
                            callback(value)
                        }
                        return Unit
                    }
                }

                var lastError: Throwable? = null
                for (instance in instancesToTry) {
                    runCatching {
                        val instType = instance.javaClass
                        val searchMethod = instType.methods.firstOrNull {
                            it.name == "search" && it.parameterTypes.lastOrNull()?.name == "kotlin.coroutines.Continuation"
                        } ?: error("search method missing")
                        val searchArgs = if (searchMethod.parameterTypes.size == 3) listOf(request.title, 1) else listOf(request.title)
                        val searchResult = firstResult(invokeSuspend(searchMethod, instance, searchArgs))
                        val foundUrl = property(searchResult, "getUrl") as? String
                        if (foundUrl.isNullOrBlank()) error("title search returned no URL")

                        val loadMethod = instType.methods.firstOrNull { it.name == "load" && it.parameterTypes.size == 2 }
                            ?: error("load method missing")
                        val loaded = invokeSuspend(loadMethod, instance, listOf(foundUrl))
                        val loadedUrl = (property(loaded, "getUrl") as? String).orEmpty().ifBlank { foundUrl }

                        val linkMethod = instType.methods.firstOrNull { it.name == "loadLinks" && it.parameterTypes.size == 5 }
                            ?: error("loadLinks method missing")
                        invokeSuspend(linkMethod, instance, listOf(loadedUrl, false, subtitleCallback, linkCallback))
                    }.onFailure { lastError = it }
                    if (emittedAny) break
                }
                if (!emittedAny && lastError != null) throw lastError!!
                true
            }
            if (completed == null) MovieFoxSettingsDialog.logTimeout(key, request.title, 30L, "CS3_EXTERNAL")
            errors[spec.module] = if (completed == null) "timed out after 30s" else "loaded; player validation required"
        } catch (e: CancellationException) { throw e
        } catch (e: Throwable) { report("${spec.module}/$key", e)
        } finally { purgeStrayBridgeApis() }
    }

    suspend fun enrich(request: Request): Request {
        if (!request.anime || request.anilist != null) return request
        return try {
            withTimeoutOrNull(15_000L) {
                val cl = loader("StreamPlay")
                val method = cl.loadClass("com.phisher98.ProvidersListKt").declaredMethods.single {
                    it.name == "getAnimeIds" && it.parameterTypes.size == 2
                }.apply { isAccessible = true }
                val ids = suspendCoroutineUninterceptedOrReturn<Any?> { continuation ->
                    method.invoke(null, playData(cl, request), continuation)
                }
                if (ids == null) request else request.copy(
                    mal = getter(ids, "getMalId") as? Int,
                    anilist = getter(ids, "getAnilistId") as? Int)
            } ?: request
        } catch (e: Throwable) { report("StreamPlay/anime-metadata", e); request }
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun load(key: String, request: Request, subtitle: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit) = withContext(Dispatchers.IO) {
        // Prefer the bundled StreamPlay/StreamHubOne mapping when a key exists
        // in both registries (MovieBox/UHDMovies); the external binary is a
        // fallback for standalone CS3 providers only.
        val normalizedKey = key.lowercase()
        if (external.containsKey(normalizedKey)) {
            val externalLinks = AtomicInteger(0)
            loadExternal(normalizedKey, request, subtitle) { link ->
                externalLinks.incrementAndGet()
                callback(link)
            }
            // A supplied standalone CS3 implementation is preferred for the
            // matching row; the registry implementation is the bounded fallback.
            val registryKey = registryAliases[normalizedKey] ?: normalizedKey
            if (externalLinks.get() > 0 || MovieFoxCs3Catalog.entries.none { it.key == registryKey }) {
                return@withContext
            }
        }
        val registryKey = registryAliases[normalizedKey] ?: normalizedKey
        for (entry in MovieFoxCs3Catalog.entries.filter { it.key == registryKey }) {
            val count = AtomicInteger()
            val emitted: (ExtractorLink) -> Unit = { link ->
                // Count only candidates that can actually reach the player.  This
                // lets the next provider/mirror run when the first one emits a
                // challenge page, blob URL, or an explicitly HEVC-only file.
                if (isUsablePlaybackCandidate(link)) {
                    count.incrementAndGet()
                    callback(link)
                }
            }
            val diagnosticKey = "${entry.module}/${entry.id}"
            try {
                val completed = withTimeoutOrNull(25_000L) {
                    val cl = loader(entry.module)
                    if (entry.module == "StreamPlay") {
                        if (entry.id.equals("enma", true)) {
                            val decryptor = cl.loadClass("com.phisher98.EnmaDecryptor")
                            decryptor.getMethod("startInit").invoke(decryptor.getField("INSTANCE").get(null))
                        }
                        val definitions = cl.loadClass("com.phisher98.ProvidersListKt").getMethod("buildProviders").invoke(null) as List<*>
                        val def = definitions.filterNotNull().single { getter(it, "getId") == entry.id }
                        val invokeObj = getter(def, "getInvoke") ?: error("getInvoke returned null")
                        val api = cl.loadClass("com.phisher98.StreamPlay").getField("dahmerMoviesAPI").get(null) as String
                        val prefs = context!!.getSharedPreferences("StreamPlay", Context.MODE_PRIVATE)
                        val provider = cl.loadClass("com.phisher98.StreamPlay").getConstructor(android.content.SharedPreferences::class.java).newInstance(prefs)
                        val token = getter(provider, "getToken") as? String ?: ""
                        val suspendFn = invokeObj.javaClass.methods.firstOrNull {
                            it.name == "invoke" && it.parameterTypes.size == 6
                        } ?: error("StreamPlay invoke method not found")
                        invokeSuspend(suspendFn, invokeObj, listOf(playData(cl, request), subtitle, emitted, token, api))
                    } else {
                        initializeHub(cl)
                        val registry = cl.loadClass("com.hindi.providers.SourceRegistry").getField("INSTANCE").get(null)
                        val definitions = getter(registry, "getBuiltInProviders") as List<*>
                        val def = definitions.filterNotNull().single { getter(it, "getKey") == entry.id }
                        val scopes = (getter(def, "getScopes") as Set<*>).map { it.toString() }
                        val scope = if (request.anime) "ANIME" else if (request.cartoon) "CARTOON" else if (request.tv) "SERIES" else "MOVIE"
                        if (scope !in scopes && "SUBTITLES" !in scopes) return@withTimeoutOrNull true
                        val handler = getter(def, if (request.anime) "getExecuteAnime" else "getExecuteStandard")
                            ?: return@withTimeoutOrNull true
                        val provider = cl.loadClass("com.hindi.providers.SourceProviders").getField("INSTANCE").get(null)
                        val suspendFn = handler.javaClass.methods.firstOrNull {
                            it.name == "invoke" && it.parameterTypes.size == 5
                        } ?: error("SourceHub invoke method not found")
                        invokeSuspend(suspendFn, handler, listOf(provider, hubData(cl, request), subtitle, emitted))
                    }
                    true
                }
                if (completed == null) MovieFoxSettingsDialog.logTimeout(diagnosticKey, request.title, 25L, "CS3_BACKEND")
                errors[diagnosticKey] = if (completed == null) "timed out after 25s" else if (count.get() > 0) "links returned; player validation required" else "no video links for this title"
            } catch (e: Throwable) { report(diagnosticKey, e) }
            if (count.get() > 0) break
        }
    }

    private fun enabled(): Boolean = context?.let { MovieFoxSettingsDialog.isExtractorEnabled(it, "cs3_hosts") } ?: false
    private fun hostEnabled(delegate: ExtractorApi, url: String): Boolean {
        val ctx = context ?: return false
        val own = "cs3ext_" + delegate.javaClass.simpleName.lowercase()
        if (!MovieFoxSettingsDialog.isExtractorEnabled(ctx, own)) return false
        val h = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull().orEmpty()
        val group = when {
            "gdflix" in h -> "gdflix"
            "gdlink" in h -> "gdlink"
            "fastdl" in h || "hubcdn" in h -> "fastdl"
            "vcloud" in h -> "vcloud"
            listOf("hubcloud", "mcloud", "vicloud", "hubstream").any { it in h } -> "hubcloud"
            "driveleech" in h || "driveseed" in h -> "uhd_drive"
            "hubdrive" in h -> "gamerxyt"
            "pixeldrain" in h -> "pixeldrain"
            "gofile" in h -> "gofile"
            "streamtape" in h -> "streamtape"
            "voe." in h -> "voe"
            "linksmod" in h || "howblogs" in h -> "link_wrappers"
            "buzzheavier" in h || "vikingfile" in h || h.startsWith("transfer.") -> "file_hosts"
            "skydrop" in h -> "vegadrive"
            else -> null
        }
        return group == null || MovieFoxSettingsDialog.isExtractorEnabled(ctx, group)
    }

    @Synchronized fun extractors(): List<ExtractorApi> {
        hosts?.let { return it }
        val originals = mutableListOf<ExtractorApi>()
        for ((module, className) in MovieFoxCs3Catalog.extractors) {
            try { originals += loader(module).loadClass(className).getConstructor().newInstance() as ExtractorApi }
            catch (e: Throwable) { report("$module/$className", e) }
        }
        // The supplied standalone providers carry their own DEX extractors.
        // Register those with the single MovieFox plugin too, so its embedded
        // MainAPI classes can resolve the same hosts without installing extra
        // provider plugins.
        val additionalModules = listOf(
            "Play4u", "JustPlay", "HiCine", "ZeeFliz4k", "TheMovieFlix", "NetMovie",
            "MoviesHunt", "KmMovies", "India4Movies", "FourKHDHub", "AniVortex", "CineVood", "Castle",
            "HDPlay4u", "MovieBoxLatest", "Movies4uLatest", "KmMoviesLatest", "India4MoviesLatest",
            "AnimeDubHindi", "FourKHDHubLatest", "MovieLinkBD", "MoviesHuntLatest"
        )
        for (module in additionalModules) {
            try {
                val cl = loader(module)
                for (className in MovieFoxAdditionalCs3Payload.extractors(module)) {
                    runCatching {
                        originals += cl.loadClass(className).getConstructor().newInstance() as ExtractorApi
                    }.onFailure { report("$module/$className", it) }
                }
            } catch (e: Throwable) { report("$module/extractors", e) }
        }
        // One dispatcher per URL: try alternative implementations instead of shadowing them.
        val result = originals.groupBy { it.mainUrl.trimEnd('/').lowercase() }.values.map { Chain(it) }
        hosts = result
        purgeStrayBridgeApis()
        return result
    }

    suspend fun resolve(url: String, referer: String?, subtitle: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean {
        if (!enabled()) return false
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: return false
        var count = 0
        for (extractor in extractors()) {
            if (!matchesHost(host, extractor.mainUrl)) continue
            extractor.getUrl(url, referer, subtitle) {
                // A callback is not necessarily a playable link: several extractors
                // emit placeholders, challenge pages, or HEVC-only files first.
                // Do not stop the mirror chain until a usable candidate is emitted.
                if (isUsablePlaybackCandidate(it)) {
                    count++
                    callback(it)
                }
            }
            if (count > 0) return true
        }
        return false
    }

    internal fun matchesHost(host: String, mainUrl: String): Boolean {
        val pattern = mainUrl.substringAfter("://", "").substringBefore('/').lowercase()
        if (pattern.isBlank() || '@' in pattern || ':' in pattern) return false
        if ('*' !in pattern) return host == pattern || host.endsWith(".$pattern")
        val labels = pattern.split('.')
        if (labels.any { it != "*" && !it.matches(Regex("[a-z0-9-]+")) }) return false
        val regex = labels.joinToString("\\.") {
            if (it == "*") "[a-z0-9-]+(?:\\.[a-z0-9-]+)*" else Regex.escape(it)
        }
        return Regex("^$regex$").matches(host)
    }

    private class Chain(private val delegates: List<ExtractorApi>) : ExtractorApi() {
        override val name = "MovieFox CS3: " + delegates.first().name
        override val mainUrl = delegates.first().mainUrl
        override val requiresReferer = delegates.any { it.requiresReferer }
        override suspend fun getUrl(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit) {
            if (!enabled()) return
            for (delegate in delegates) {
                if (!hostEnabled(delegate, url)) continue
                var count = 0
                try {
                    withTimeoutOrNull(12_000L) {
                        delegate.getUrl(url, referer, subtitleCallback) { link ->
                            if (isUsablePlaybackCandidate(link)) {
                                count++
                                callback(link)
                            }
                        }
                    }
                } catch (e: Throwable) { report("host/${delegate.javaClass.name}", e) }
                if (count > 0) return
            }
        }
    }

    /**
     * Keep the fallback chain alive when an extractor returns a non-playable
     * placeholder.  Only an explicitly identified HEVC/H.265 stream is skipped;
     * an AVC/x264 MKV remains valid and is passed through unchanged.
     */
    private fun isUsablePlaybackCandidate(link: ExtractorLink): Boolean {
        val url = link.url.trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return false
        // Keep this adapter compatible with older CloudStream ExtractorLink
        // stubs too; optional metadata is read reflectively.
        val metadata = listOf("name", "source", "extractorData").mapNotNull { prop ->
            runCatching {
                val getter = link.javaClass.methods.firstOrNull {
                    it.name.equals("get${prop.replaceFirstChar { c -> c.uppercase() }}", true) && it.parameterTypes.isEmpty()
                }
                getter?.invoke(link)?.toString()
            }.getOrNull()
        }.joinToString(" ")
        val low = "$metadata $url".lowercase()
        val explicitHevc = Regex("(?i)(?:\\bhevc\\b|\\bh\\.?265\\b|\\bh265\\b|\\bx265\\b|\\bhvc1\\b|\\bvideo/x-matroska\\b)").containsMatchIn(low)
        if (explicitHevc && preferH264Enabled()) return false
        return true
    }

    private fun preferH264Enabled(): Boolean = runCatching {
        val cls = Class.forName("com.hungrysturdy.MovieFoxSettingsDialog")
        val instance = cls.getField("INSTANCE").get(null)
        val method = cls.methods.firstOrNull { it.name == "isPreferH264" && it.parameterTypes.size == 1 }
        (method?.invoke(instance, context) as? Boolean) ?: true
    }.getOrDefault(true)
}

