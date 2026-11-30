package com.lagradost.cloudstream3.ui.search

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.APIHolder.apis
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.debugAssert
import com.lagradost.cloudstream3.mvvm.debugWarning
import com.lagradost.cloudstream3.mvvm.launchSafe
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.home.HomeViewModel
import com.lagradost.cloudstream3.ui.universe.DIRECT_MUSIC_API_NAME
import com.lagradost.cloudstream3.ui.universe.DIRECT_RADIO_API_NAME
import com.lagradost.cloudstream3.ui.universe.DirectMusicPlayerManager
import com.lagradost.cloudstream3.ui.universe.DirectRadioPlayerManager
import com.lagradost.cloudstream3.ui.universe.MissaMusicProviders
import com.lagradost.cloudstream3.ui.universe.MissaRadioProviders
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import com.lagradost.cloudstream3.ui.universe.MissaDeviceProfile
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap


data class ExpandableSearchList(
    var list: List<SearchResponse>, var currentPage: Int, var hasNext: Boolean,
)

const val SEARCH_HISTORY_KEY = "search_history"

class SearchViewModel : ViewModel() {
    private val _searchResponse: MutableLiveData<Resource<ExpandableSearchList>> =
        MutableLiveData()
    val searchResponse: LiveData<Resource<ExpandableSearchList>> get() = _searchResponse

    private val _currentSearch: MutableLiveData<Map<String, ExpandableSearchList>> =
        MutableLiveData()
    val currentSearch: LiveData<Map<String, ExpandableSearchList>> get() = _currentSearch

    private val _currentHistory: MutableLiveData<List<SearchHistoryItem>> = MutableLiveData()
    val currentHistory: LiveData<List<SearchHistoryItem>> get() = _currentHistory

    private val _searchSuggestions: MutableLiveData<List<String>> = MutableLiveData()
    val searchSuggestions: LiveData<List<String>> get() = _searchSuggestions

    private var suggestionJob: Job? = null

    private var repos = apis.withLock { apis.map { APIRepository(it) } }

    fun clearSearch() {
        _searchResponse.postValue(Resource.Success(ExpandableSearchList(emptyList(), 0, false)))
        _currentSearch.postValue(emptyMap())
        expandableSearches.clear()
    }

    var lastQuery: String? = null

    /** Save which providers can searched again and which search result page they are on.
     * Maps provider name to search list.
     * @see [HomeViewModel.expandable] */
    private val expandableSearches: MutableMap<String, ExpandableSearchList> = ConcurrentHashMap()

    private companion object {
        const val SEARCH_PROVIDER_TIMEOUT_MS = 12_000L
    }

    private var currentSearchIndex = 0
    private var onGoingSearch: Job? = null

    fun reloadRepos() {
        repos = apis.withLock { apis.map { APIRepository(it) } }
    }

    fun searchAndCancel(
        query: String,
        providersActive: Set<String> = setOf(),
        ignoreSettings: Boolean = false,
        isQuickSearch: Boolean = false,
        saveToHistory: Boolean = !isQuickSearch,
    ) {
        currentSearchIndex++
        onGoingSearch?.cancel()
        onGoingSearch = search(query, providersActive, ignoreSettings, isQuickSearch, saveToHistory)
    }

    /**
     * 4.9.8 : recherche validée (touche Entrée) alors que les résultats de la même recherche,
     * lancée pendant la frappe, sont déjà là : on l'ajoute seulement à l'historique, sans
     * interroger toutes les extensions une seconde fois. Vrai si c'était le cas.
     */
    fun saveHistoryIfSameQuery(query: String): Boolean {
        val clean = MissaMusicProviders.sanitizeMusicQuery(query).ifBlank { query.trim() }
        if (clean.length <= 1 || clean != lastQuery) return false
        saveHistory(query)
        updateHistory()
        return true
    }

    private fun saveHistory(query: String) {
        val key = query.hashCode().toString()
        setKey(
            "$currentAccount/$SEARCH_HISTORY_KEY",
            key,
            SearchHistoryItem(
                searchedAt = System.currentTimeMillis(),
                searchText = query,
                type = emptyList(), // TODO implement tv type
                key = key,
            )
        )
    }

    fun updateHistory() = ioSafe {
        val items = getKeys("$currentAccount/$SEARCH_HISTORY_KEY")?.mapNotNull {
            getKey<SearchHistoryItem>(it)
        }?.sortedByDescending { it.searchedAt } ?: emptyList()
        _currentHistory.postValue(items)
    }

    /**
     * Fetches search suggestions with debouncing.
     * Waits 300ms before making the API call to avoid too many requests.
     * 
     * @param query The search query to get suggestions for
     */
    fun fetchSuggestions(query: String) {
        suggestionJob?.cancel()
        
        if (query.isBlank() || query.length < 2) {
            _searchSuggestions.postValue(emptyList())
            return
        }
        
        suggestionJob = ioSafe {
            delay(300) // Debounce
            val suggestions = SearchSuggestionApi.getSuggestions(query)
            _searchSuggestions.postValue(suggestions)
        }
    }

    /**
     * Clears the current search suggestions.
     */
    fun clearSuggestions() {
        suggestionJob?.cancel()
        _searchSuggestions.postValue(emptyList())
    }

    private val lock: MutableSet<String> = mutableSetOf()

    // ExpandableHomepageList because the home adapter is reused in the search fragment
    suspend fun expandAndReturn(name: String): HomeViewModel.ExpandableHomepageList? {
        if (lock.contains(name)) return null
        val query = lastQuery ?: return null
        val repo = repos.find { it.name == name } ?: return null

        lock += name

        expandableSearches[name]?.let { current ->
            debugAssert({ !current.hasNext }) {
                "Expand called when not needed"
            }

            val nextPage = current.currentPage + 1
            val next = repo.search(query, nextPage)
            if (next is Resource.Success) {
                val nextValue = next.value
                expandableSearches[name]?.apply {
                    this.hasNext = nextValue.hasNext
                    this.currentPage = nextPage

                    debugWarning({ nextValue.items.any { outer -> this.list.any { it.url == outer.url } } }) {
                        "Expanded search contained an item that was previously already in the list.\nQuery = $query, ${nextValue.items} = ${this.list}"
                    }

                    // just to be sure we are not adding the same shit for some reason
                    // Avoids weird behavior in the recyclerview by recreating the list
                    this.list = (this.list + nextValue.items).distinctBy { it.url }
                } ?: debugWarning {
                    "Expanded an item not in search load named $name, current list is ${expandableSearches.keys}"
                }
            } else {
                current.hasNext = false
            }

            _searchResponse.postValue(Resource.Success(bundleSearch(expandableSearches)))
            _currentSearch.postValue(expandableSearches)
        }

        lock -= name

        val item = expandableSearches[name] ?: return null
        return HomeViewModel.ExpandableHomepageList(
            HomePageList(name, item.list),
            item.currentPage,
            item.hasNext
        )
    }

    private fun bundleSearch(lists: MutableMap<String, ExpandableSearchList>): ExpandableSearchList {
        if (lists.size == 1) {
            return lists.values.first()
        }

        val list = ArrayList<SearchResponse>()
        val seenKeys = HashSet<String>()
        val nestedList =
            lists.map { it.value.list }

        // I do it this way to move the relevant search results to the top
        var index = 0
        while (true) {
            var added = 0
            for (sublist in nestedList) {
                if (sublist.size > index) {
                    val candidate = sublist[index]
                    if (seenKeys.add("${candidate.apiName}|${candidate.url}")) {
                        list.add(candidate)
                    }
                    added++
                }
            }
            if (added == 0) break
            index++
        }

        return ExpandableSearchList(list, 1, false)
    }

    private fun search(
        query: String,
        providersActive: Set<String>,
        ignoreSettings: Boolean = false,
        isQuickSearch: Boolean = false,
        saveToHistory: Boolean = !isQuickSearch,
    ) =
        viewModelScope.launchSafe {
            val currentIndex = currentSearchIndex
            if (query.length <= 1) {
                clearSearch()
                return@launchSafe
            }

            // 4.9.8 : seules les recherches validées vont dans l'historique (avant, chaque pause
            // pendant la frappe y ajoutait « spi », « spide », « spider »…).
            if (saveToHistory) saveHistory(query)

            _searchResponse.postValue(Resource.Loading())
            _currentSearch.postValue(emptyMap())
            expandableSearches.clear()

            val effectiveQuery = MissaMusicProviders.sanitizeMusicQuery(query).ifBlank { query.trim() }
            if (effectiveQuery.length <= 1) {
                clearSearch()
                return@launchSafe
            }
            lastQuery = effectiveQuery

            withContext(Dispatchers.IO) { // This interrupts UI otherwise
                coroutineScope {
                    val musicSearchJob = if (!isQuickSearch) {
                        async {
                            val tracks = DirectMusicPlayerManager.searchTracksOnline(effectiveQuery)
                            if (currentSearchIndex == currentIndex && tracks.isNotEmpty()) {
                                val sections = MissaMusicProviders.partitionMusicSearchResults(tracks, effectiveQuery)
                                if (sections.trendingClips.isNotEmpty()) {
                                    expandableSearches[MissaMusicProviders.GLOBAL_SEARCH_TRENDING_CLIPS_KEY] =
                                        ExpandableSearchList(sections.trendingClips.map { it.toSearchResponse() }, 1, false)
                                }
                                if (sections.recentClips.isNotEmpty()) {
                                    expandableSearches[MissaMusicProviders.GLOBAL_SEARCH_RECENT_CLIPS_KEY] =
                                        ExpandableSearchList(sections.recentClips.map { it.toSearchResponse() }, 1, false)
                                }
                                if (sections.playlistsAndAlbums.isNotEmpty()) {
                                    expandableSearches[MissaMusicProviders.GLOBAL_SEARCH_PLAYLISTS_KEY] =
                                        ExpandableSearchList(sections.playlistsAndAlbums.map { it.toSearchResponse() }, 1, false)
                                }
                                val singlesOrAll = sections.songsAndSingles.ifEmpty { sections.allRanked }
                                if (singlesOrAll.isNotEmpty()) {
                                    expandableSearches[MissaMusicProviders.PROVIDER_YOUTUBE_MUSIC] =
                                        ExpandableSearchList(singlesOrAll.map { it.toSearchResponse() }, 1, false)
                                }
                                _currentSearch.postValue(expandableSearches.toMap())
                            }
                        }
                    } else null

                    val radioSearchJob = if (!isQuickSearch) {
                        async {
                            DirectRadioPlayerManager.searchStationsOnline(effectiveQuery)
                            val matchingStations = DirectRadioPlayerManager.allPresetStations()
                                .filter { MissaRadioProviders.matchesStationQuery(it, effectiveQuery) }
                                .take(24)
                                .map { it.toSearchResponse() }
                            if (currentSearchIndex == currentIndex && matchingStations.isNotEmpty()) {
                                expandableSearches[DIRECT_RADIO_API_NAME] =
                                    ExpandableSearchList(matchingStations, 1, false)
                                _currentSearch.postValue(expandableSearches.toMap())
                            }
                        }
                    } else null

                    // 4.9.5 (audit TV 512 Mo) : toutes les extensions étaient interrogées en même
                    // temps (332 fils, 141 connexions, gels de 39 s, 1 min 30 avant les premiers
                    // résultats). Au plus 3 à la fois sur appareil léger (8 sinon), et 12 s au
                    // plus par extension : les résultats s'affichent au fil des réponses.
                    val limiter = Semaphore(MissaDeviceProfile.parallelism(normal = 8, light = 3))
                    repos.filter { a ->
                        (ignoreSettings || (providersActive.isEmpty() || providersActive.contains(a.name))) && (!isQuickSearch || a.hasQuickSearch)
                    }.amap { a -> // Parallel
                        if (currentSearchIndex != currentIndex) return@amap
                        val search = limiter.withPermit {
                            if (currentSearchIndex != currentIndex) return@withPermit null
                            withTimeoutOrNull(SEARCH_PROVIDER_TIMEOUT_MS) {
                                if (isQuickSearch) a.quickSearch(effectiveQuery) else a.search(effectiveQuery, 1)
                            }
                        } ?: return@amap
                        if (currentSearchIndex != currentIndex) return@amap
                        if (search is Resource.Success) {
                            val searchValue = search.value
                            if (searchValue.items.isNotEmpty()) {
                                expandableSearches[a.name] =
                                    ExpandableSearchList(searchValue.items, 1, searchValue.hasNext)
                            }
                        }

                        _currentSearch.postValue(expandableSearches.toMap())
                    }

                    musicSearchJob?.await()
                    radioSearchJob?.await()
                }

                if (currentSearchIndex != currentIndex) return@withContext // this should prevent rewrite of existing data bug

                _currentSearch.postValue(expandableSearches.toMap())
                val list = bundleSearch(expandableSearches)

                _searchResponse.postValue(Resource.Success(list))
            }
        }
}
