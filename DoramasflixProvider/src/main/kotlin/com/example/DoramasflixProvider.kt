package com.example

import android.util.Log
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class DoramasflixProvider:MainAPI() {
    companion object  {
        private const val TAG = "DoramasFlix"
        private const val doraflixapi = "https://doraflix.fluxcedene.net/api/gql"
        private val mediaType = "application/json; charset=utf-8".toMediaType()
    }

    // El API devuelve 502 con cuerpo "error code: 502" (text/plain) cuando esta caido.
    // parsed<> lo mandaba directo a Jackson y crasheaba. Validamos estado/cuerpo antes.
    private suspend fun postGql(body: String): MainDoramas? = try {
        val resp = app.post(
            doraflixapi,
            headers = mapOf(
                "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/147.0.0.0 Safari/537.36",
                "Origin" to mainUrl,
                "Referer" to "$mainUrl/"
            ),
            requestBody = body.toRequestBody(mediaType),
            timeout = 20L
        )
        val text = resp.text
        if (resp.code != 200 || !text.trimStart().startsWith("{")) {
            Log.w(TAG, "API HTTP ${resp.code} sin JSON: ${text.take(120)}")
            null
        } else {
            tryParseJson<MainDoramas>(text)
        }
    } catch (e: Exception) {
        Log.w(TAG, "API error: ${e::class.simpleName}: ${e.message}")
        null
    }

    override var mainUrl = "https://doramasflix.co"
    override var name = "DoramasFlix"
    override var lang = "mx"
    override val hasMainPage = true
    override val hasChromecastSupport = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.AsianDrama,
    )

    data class MainDoramas (
        @JsonProperty("data" ) var data : DataDoramas? = DataDoramas()
    )
    data class DataDoramas (
        @JsonProperty("listDoramas" ) var listDoramas : ArrayList<ListDoramas>? = arrayListOf(),
        @JsonProperty("searchDorama" ) var searchDorama : ArrayList<ListDoramas>? = arrayListOf(),
        @JsonProperty("searchMovie"  ) var searchMovie  : ArrayList<ListDoramas>?  = arrayListOf(),
        @JsonProperty("listSeasons" ) var listSeasons : ArrayList<ListDoramas>? = arrayListOf(),
        @JsonProperty("detailDorama" ) var detailDorama : DetailDoramaandDoramaMeta? = DetailDoramaandDoramaMeta(),
        @JsonProperty("detailMovie" ) var detailMovie : DetailDoramaandDoramaMeta? = DetailDoramaandDoramaMeta(),
        @JsonProperty("paginationEpisode" ) var paginationEpisode : PaginationEpisode? = PaginationEpisode(),
        @JsonProperty("detailEpisode" ) var detailEpisode : DetailDoramaandDoramaMeta? = DetailDoramaandDoramaMeta(),
        @JsonProperty("carrouselMovies" ) var carrouselMovies : ArrayList<ListDoramas>? = arrayListOf(),
        @JsonProperty("paginationDorama" ) var paginationDorama : ListDoramas? = ListDoramas(),
        @JsonProperty("paginationMovie" ) var paginationMovie : ListDoramas? = ListDoramas()
    )

    data class ListDoramas (
        @JsonProperty("_id"         ) var Id         : String?  = null,
        @JsonProperty("name"        ) var name       : String?  = null,
        @JsonProperty("name_es"     ) var nameEs     : String?  = null,
        @JsonProperty("slug"        ) var slug       : String?  = null,
        @JsonProperty("poster_path" ) var posterPath : String?  = null,
        @JsonProperty("isTVShow"    ) var isTVShow   : Boolean? = null,
        @JsonProperty("poster"      ) var poster     : String?  = null,
        @JsonProperty("__typename"  ) var _typename  : String?  = null,
        @JsonProperty("season_number" ) var seasonNumber : Int?    = null,
        @JsonProperty("items"      ) var items     : ArrayList<ListDoramas>? = arrayListOf(),
    )

    data class DetailDoramaandDoramaMeta (
        @JsonProperty("_id"              ) var Id             : String?           = null,
        @JsonProperty("name"             ) var name           : String?           = null,
        @JsonProperty("slug"             ) var slug           : String?           = null,
        @JsonProperty("names"            ) var names          : String?           = null,
        @JsonProperty("name_es"          ) var nameEs         : String?           = null,
        @JsonProperty("overview"         ) var overview       : String?           = null,
        @JsonProperty("languages"        ) var languages      : ArrayList<String>? = arrayListOf(),
        @JsonProperty("poster_path"      ) var posterPath     : String?           = null,
        @JsonProperty("backdrop_path"    ) var backdropPath   : String?           = null,
        @JsonProperty("isTVShow"         ) var isTVShow       : Boolean?          = null,
        @JsonProperty("poster"           ) var poster         : String?           = null,
        @JsonProperty("trailer"          ) var trailer        : String?           = null,
        @JsonProperty("videos"           ) var videos         : ArrayList<String>? = arrayListOf(),
        @JsonProperty("backdrop"         ) var backdrop       : String?           = null,
        @JsonProperty("genres"           ) var genres         : ArrayList<GenresAndLabels>? = arrayListOf(),
        @JsonProperty("labels"           ) var labels         : ArrayList<GenresAndLabels>? = arrayListOf(),
        @JsonProperty("__typename"       ) var _typename      : String?           = null,
        @JsonProperty("links_online"  ) var linksOnline  : ArrayList<LinksOnline>? = arrayListOf(),
        @JsonProperty("still_path"     ) var stillPath     : String? = null,
        @JsonProperty("episode_number" ) var episodeNumber : Int?    = null,
        @JsonProperty("season_number"  ) var seasonNumber  : Int?    = null,
        @JsonProperty("air_date"       ) var airDate       : String? = null,
        @JsonProperty("serie_id"       ) var serieId       : String? = null,
        @JsonProperty("season_poster"  ) var seasonPoster  : String? = null,
        @JsonProperty("serie_poster"   ) var seriePoster   : String? = null,
        @JsonProperty("views") var views: String? = null,
        @JsonProperty("quality") var quality: String? = null,
        @JsonProperty("country") var country: String? = null,
        @JsonProperty("content_rating") var contentRating: String? = null,
        @JsonProperty("rating") var rating: Double? = null,
        @JsonProperty("status") var status: String? = null,
        @JsonProperty("premiere") var premiere: Boolean? = null,
        @JsonProperty("first_air_date") var firstAirDate: String? = null,
        @JsonProperty("release_date") var releaseDate: String? = null,
        @JsonProperty("runtime") var runtime: Int? = null,
        @JsonProperty("episode_run_time") var episodeRunTime: ArrayList<Int>? = arrayListOf(),
    )


    data class LinksOnline (
        @JsonProperty("page"   ) var page   : String? = null,
        @JsonProperty("server" ) var server : String? = null,
        @JsonProperty("link"   ) var link   : String? = null,
        @JsonProperty("lang"   ) var lang   : String? = null
    )

    data class GenresAndLabels (
        @JsonProperty("name"       ) var name      : String? = null,
        @JsonProperty("slug"       ) var slug      : String? = null,
        @JsonProperty("__typename" ) var _typename : String? = null
    )

    data class DoramasInfo (
        @JsonProperty("id"   ) var id   : String? = null,
        @JsonProperty("slug" ) var slug : String? = null,
        @JsonProperty("type" ) var type : String? = null,
        @JsonProperty("isTV" ) var isTV : Boolean? = null
    )

    data class PaginationEpisode (
        @JsonProperty("items"      ) var items     : ArrayList<DetailDoramaandDoramaMeta> = arrayListOf(),
        @JsonProperty("__typename" ) var _typename : String?          = null
    )

    data class DoramasServer(
        @JsonProperty("server") var server: String? = null,
        @JsonProperty("lang") var lang: String? = null,
        @JsonProperty("link") var link: String? = null,
        @JsonProperty("name") var name: String? = null
    )

    private fun getImageUrl(link: String?): String? {
        if (link.isNullOrEmpty()) {
            return null
        }

        return when {
            link.startsWith("http://") || link.startsWith("https://") -> link
            link.startsWith("/") -> "https://image.tmdb.org/t/p/w1280$link"
            else -> "https://image.tmdb.org/t/p/w1280/$link"
        }
    }

    private fun getLangById(id: String?): String {
        return when(id) {
            "13109", "coreano", "ko" -> "Coreano"
            "13110", "japones", "ja" -> "Japones"
            "13111", "mandarin", "zh" -> "Mandarin"
            "13112", "tailandes", "th" -> "Tailandes"
            "37", "espanol", "español", "castellano" -> "Castellano"
            "38", "latino", "es" -> "Español Latino"
            "13109", "sub", "subtitulado", "en" -> "Subtitulado"
            else -> id ?: "Sub"
        }
    }

    private fun fixHostsLinks(url: String): String {
        return url
            .replaceFirst("https://swdyu.com", "https://streamwish.to")
            .replaceFirst("https://uqload.to", "https://uqload.co")
            .replaceFirst("https://hglink.to", "https://streamwish.to")
            .replaceFirst("https://cybervynx.com", "https://streamwish.to")
            .replaceFirst("https://dumbalag.com", "https://streamwish.to")
            .replaceFirst("https://mivalyo.com", "https://vidhidepro.com")
            .replaceFirst("https://dinisglows.com", "https://vidhidepro.com")
            .replaceFirst("https://dhtpre.com", "https://vidhidepro.com")
            .replaceFirst("https://filemoon.link", "https://filemoon.sx")
            .replaceFirst("https://sblona.com", "https://watchsb.com")
            .replaceFirst("https://lulu.st", "https://lulustream.com")
            .replaceFirst("https://uqload.io", "https://uqload.com")
            .replaceFirst("https://uqload.cx", "https://uqload.com")
            .replaceFirst("https://do7go.com", "https://dood.la")
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse? {
        val items = ArrayList<HomePageList>()
        val doramasBody = "{\"operationName\":\"listDoramasMobile\",\"variables\":{\"filter\":{\"isTVShow\":false},\"limit\":32,\"sort\":\"_ID_DESC\"},\"query\":\"query listDoramasMobile(\$limit: Int, \$skip: Int, \$sort: SortFindManyDoramaInput, \$filter: FilterFindManyDoramaInput) {\\n  listDoramas(limit: \$limit, skip: \$skip, sort: \$sort, filter: \$filter) {\\n    _id\\n    name\\n    name_es\\n    slug\\n    poster_path\\n    isTVShow\\n    poster\\n    __typename\\n  }\\n}\\n\"}"
        val peliculasBody = "{\"operationName\":\"paginationMovie\",\"variables\":{\"perPage\":32,\"sort\":\"CREATEDAT_DESC\",\"filter\":{},\"page\":1},\"query\":\"query paginationMovie(\$page: Int, \$perPage: Int, \$sort: SortFindManyMovieInput, \$filter: FilterFindManyMovieInput) {\\n  paginationMovie(page: \$page, perPage: \$perPage, sort: \$sort, filter: \$filter) {\\n    count\\n    pageInfo {\\n      currentPage\\n      hasNextPage\\n      hasPreviousPage\\n      __typename\\n    }\\n    items {\\n      _id\\n      name\\n      name_es\\n      slug\\n      names\\n      poster_path\\n      poster\\n      __typename\\n    }\\n    __typename\\n  }\\n}\\n\"}"
        val variedadesBody = "{\"operationName\":\"paginationDorama\",\"variables\":{\"perPage\":32,\"sort\":\"CREATEDAT_DESC\",\"filter\":{\"isTVShow\":true},\"page\":1},\"query\":\"query paginationDorama(\$page: Int, \$perPage: Int, \$sort: SortFindManyDoramaInput, \$filter: FilterFindManyDoramaInput) {\\n  paginationDorama(page: \$page, perPage: \$perPage, sort: \$sort, filter: \$filter) {\\n    count\\n    pageInfo {\\n      currentPage\\n      hasNextPage\\n      hasPreviousPage\\n      __typename\\n    }\\n    items {\\n      _id\\n      name\\n      name_es\\n      slug\\n      names\\n      poster_path\\n      backdrop_path\\n      isTVShow\\n      poster\\n      __typename\\n    }\\n    __typename\\n  }\\n}\\n\"}"
        val listdoramas = postGql(doramasBody)?.data?.listDoramas.orEmpty()
        val pelis = postGql(peliculasBody)?.data?.paginationMovie?.items.orEmpty()
        val vari = postGql(variedadesBody)?.data?.paginationDorama?.items.orEmpty()
        Log.d(TAG, "getMainPage doramas=${listdoramas.size} pelis=${pelis.size} vari=${vari.size}")

        val home1 = listdoramas.map { tasa(it) }
        val home2 = pelis.map { tasa(it) }
        val home3 = vari.map { tasa(it) }

        if (home1.isNotEmpty()) items.add(HomePageList("Doramas", home1))
        if (home2.isNotEmpty()) items.add(HomePageList("Peliculas", home2))
        if (home3.isNotEmpty()) items.add(HomePageList("Doramas 2", home3))
        if (items.isEmpty()) {
            Log.w(TAG, "getMainPage sin datos (API caida?)")
            return null
        }
        return newHomePageResponse(items)
    }

    private fun tasa(
        info: ListDoramas
    ): SearchResponse {
        val title = info.name
        val slug = info.slug
        val poster = info.posterPath
        val realposter = getImageUrl(poster)
        val id = info.Id
        val typename = info._typename
        val istvShow = info.isTVShow
        val data = "{\"id\":\"$id\",\"slug\":\"$slug\",\"type\":\"$typename\",\"isTV\":$istvShow}"

        return newTvSeriesSearchResponse(title!!, data) {
            this.posterUrl = realposter
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val search = ArrayList<SearchResponse>()
        val bodyjson = "{\"operationName\":\"searchAll\",\"variables\":{\"input\":\"$query\"},\"query\":\"query searchAll(\$input: String!) {\\n  searchDorama(input: \$input, limit: 5) {\\n    _id\\n    slug\\n    name\\n    name_es\\n    poster_path\\n  isTVShow\\n  poster\\n    __typename\\n  }\\n  searchMovie(input: \$input, limit: 5) {\\n    _id\\n    name\\n    name_es\\n    slug\\n    poster_path\\n    poster\\n    __typename\\n  }\\n}\\n\"}"
        val response = postGql(bodyjson) ?: run {
            Log.w(TAG, "search '$query' sin respuesta del API")
            return emptyList()
        }
        val searchDorama = response.data?.searchDorama.orEmpty()
        val searchMovie = response.data?.searchMovie.orEmpty()
        searchDorama.forEach { search.add(tasa(it)) }
        searchMovie.forEach { search.add(tasa(it)) }
        Log.d(TAG, "search '$query' -> ${search.size}")
        return search
    }

    override suspend fun load(url: String): LoadResponse? {
        val fixed = url.substringAfter("https://www.comamosramen.com/")
        val parse = tryParseJson<DoramasInfo>(fixed) ?: run {
            Log.w(TAG, "load: datos invalidos en la URL")
            return null
        }
        val type = parse.type
        val tvType = if (type?.contains("Dorama") == true) TvType.AsianDrama else TvType.Movie
        val sluginfo = parse.slug
        val isMovie = tvType == TvType.Movie
        val id = parse.id

        val detailMovieBody = """{"operationName":"detailMovieExtra","variables":{"slug":"$sluginfo"},"query":"query detailMovieExtra(${"$"}slug: String!) { detailMovie(filter: {slug: ${"$"}slug}) { name name_es overview languages popularity poster_path poster backdrop_path backdrop links_online runtime release_date genres { name } labels { name } } }"}"""

        val detailDoramaRequestbody = """{"operationName":"detailDorama","variables":{"slug":"$sluginfo"},"query":"query detailDorama(${"$"}slug: String!) { detailDorama(filter: {slug: ${"$"}slug}) { _id name slug names name_es overview languages poster_path backdrop_path first_air_date episode_run_time status premiere isTVShow poster trailer backdrop genres { name } labels { name } } }"}"""

        val metadataRequestBody = if (!isMovie) detailDoramaRequestbody.toRequestBody(mediaType) else detailMovieBody.toRequestBody(mediaType)
        val metadatarequest = postGql(metadataRequestBody) ?: run {
            Log.w(TAG, "load: sin metadata del API")
            return null
        }
        val metaInfo = (if (isMovie) metadatarequest.data?.detailMovie else metadatarequest.data?.detailDorama)
            ?: run {
                Log.w(TAG, "load: metadata vacia")
                return null
            }

        val title = metaInfo?.name ?: ""
        val plot = metaInfo?.overview

        val dateString = metaInfo?.firstAirDate ?: metaInfo?.releaseDate
        val releaseYear = dateString?.split("-")?.firstOrNull()?.toIntOrNull()
        val duration = if (isMovie) metaInfo?.runtime else metaInfo?.episodeRunTime?.firstOrNull()

        val status = when {
            metaInfo?.status?.lowercase()?.contains("emisión") == true ||
                    metaInfo?.status?.lowercase()?.contains("ongoing") == true -> ShowStatus.Ongoing
            metaInfo?.premiere == true -> ShowStatus.Ongoing
            metaInfo?.firstAirDate != null -> ShowStatus.Completed
            else -> null
        }

        val tags = ArrayList<String>()
        metaInfo?.genres?.forEach { it.name?.let { name -> tags.add(name) } }
        metaInfo?.labels?.forEach { it.name?.let { name -> tags.add(name) } }

        if (!isMovie) {
            if (status == ShowStatus.Ongoing) tags.add("En Emisión")
            else if (status == ShowStatus.Completed) tags.add("Finalizado")
        }

        val poster = getImageUrl(metaInfo?.poster?.takeIf { it.isNotEmpty() } ?: metaInfo?.posterPath)
        val bgposter = getImageUrl(metaInfo?.backdrop?.takeIf { it.isNotEmpty() } ?: metaInfo?.backdropPath)

        val episodes = ArrayList<Episode>()
        var movieData: String? = ""
        val datatwo = "{\"id\":\"${parse.id}\",\"slug\":\"${parse.slug}\",\"type\":\"${parse.type}\",\"isTV\":${parse.isTV}}"

        if (!isMovie) {
            val listSeasonsbody = """{"operationName":"listSeasons","variables":{"serie_id":"$id"},"query":"query listSeasons(${"$"}serie_id: MongoID!) { listSeasons(sort: NUMBER_ASC, filter: {serie_id: ${"$"}serie_id}) { slug season_number poster_path poster backdrop __typename } }"}"""
            val response = postGql(listSeasonsbody)
            response.data?.listSeasons?.map { season ->
                val paginationepisodesBody = """{"operationName":"listEpisodesPagination","variables":{"serie_id":"$id","season_number":${season.seasonNumber},"page":1},"query":"query listEpisodesPagination(${"$"}page: Int!, ${"$"}serie_id: MongoID!, ${"$"}season_number: Float!) { paginationEpisode(page: ${"$"}page, perPage: 1000, sort: NUMBER_ASC, filter: {type_serie: \"dorama\", serie_id: ${"$"}serie_id, season_number: ${"$"}season_number}) { items { name still_path episode_number season_number slug } } }"}"""
                val episodesReq = postGql(paginationepisodesBody)
                episodesReq?.data?.paginationEpisode?.items?.forEach { item ->
                    episodes.add(newEpisode(item.slug!!) {
                        this.name = item.name
                        this.season = item.seasonNumber
                        this.episode = item.episodeNumber
                        this.posterUrl = getImageUrl(item.stillPath)
                    })
                }
            }
        } else {
            movieData = metaInfo?.linksOnline?.toJson()
        }

        return if (isMovie) {
            newMovieLoadResponse(title, datatwo, TvType.Movie, movieData) {
                this.posterUrl = poster
                this.backgroundPosterUrl = bgposter
                this.plot = plot
                this.tags = tags.distinct()
                this.year = releaseYear
                this.duration = duration
            }
        } else {
            newTvSeriesLoadResponse(title, datatwo, TvType.AsianDrama, episodes) {
                this.posterUrl = poster
                this.backgroundPosterUrl = bgposter
                this.plot = plot
                this.tags = tags.distinct()
                this.year = releaseYear
                this.duration = duration
                this.showStatus = status
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (data.contains("link")) {
            val parse = tryParseJson<List<LinksOnline>>(data) ?: run {
                Log.w(TAG, "loadLinks: datos de links invalidos")
                return false
            }
            parse.forEach { item ->
                val link = item.link
                if (!link.isNullOrBlank()) {
                    loadSourceNameExtractor(getLangById(item.lang), fixHostsLinks(link), data, subtitleCallback, callback)
                }
            }
        } else {
            val episodeSlug = data.removePrefix("https://doramasflix.co/")
                .removePrefix("http://doramasflix.co/")
                .removePrefix("$mainUrl/")

            val episodeslinkRequestbody = """{"operationName":"GetEpisodeLinks","variables":{"episode_slug":"$episodeSlug"},"query":"query GetEpisodeLinks(${"$"}episode_slug: String!) { detailEpisode(filter: {slug: ${"$"}episode_slug, type_serie: \"dorama\"}) { links_online } }"}"""
            val request = postGql(episodeslinkRequestbody)
            request?.data?.detailEpisode?.linksOnline?.forEach { item ->
                val link = item.link
                if (!link.isNullOrBlank()) {
                    loadSourceNameExtractor(getLangById(item.lang), fixHostsLinks(link), data, subtitleCallback, callback)
                }
            }
        }
        return true
    }
}

suspend fun loadSourceNameExtractor(
    source: String,
    url: String,
    referer: String? = null,
    subtitleCallback: (SubtitleFile) -> Unit,
    callback: (ExtractorLink) -> Unit,
) {
    // newExtractorLink es suspend: acumulamos y emitimos desde el cuerpo suspend.
    val collected = mutableListOf<ExtractorLink>()
    loadExtractor(url, referer, subtitleCallback) { link ->
        if (link.url.isNotBlank()) collected.add(link)
    }
    for (link in collected) {
        callback.invoke(
            newExtractorLink(
                "$source[${link.source}]",
                "$source[${link.source}]",
                link.url,
            ) {
                this.quality = link.quality
                this.type = link.type
                this.referer = link.referer
                this.headers = link.headers
                this.extractorData = link.extractorData
            }
        )
    }
}
