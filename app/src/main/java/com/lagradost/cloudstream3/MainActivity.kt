package com.lagradost.cloudstream3

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import java.util.Locale
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewTreeObserver
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.annotation.IdRes
import androidx.annotation.MainThread
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.cardview.widget.CardView
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.children
import androidx.core.view.get
import androidx.core.view.isGone
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.marginStart
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.Session
import com.google.android.gms.cast.framework.SessionManager
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.navigationrail.NavigationRailView
import com.google.android.material.snackbar.Snackbar
import com.google.common.collect.Comparators.min
import com.jaredrummler.android.colorpicker.ColorPickerDialogListener
import com.lagradost.cloudstream3.APIHolder.allProviders
import com.lagradost.cloudstream3.APIHolder.apis
import com.lagradost.cloudstream3.APIHolder.initAll
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.CommonActivity.loadThemes
import com.lagradost.cloudstream3.CommonActivity.onColorSelectedEvent
import com.lagradost.cloudstream3.CommonActivity.onDialogDismissedEvent
import com.lagradost.cloudstream3.CommonActivity.onUserLeaveHint
import com.lagradost.cloudstream3.CommonActivity.screenHeight
import com.lagradost.cloudstream3.CommonActivity.setActivityInstance
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.CommonActivity.updateLocale
import com.lagradost.cloudstream3.CommonActivity.updateTheme
import com.lagradost.cloudstream3.actions.temp.fcast.FcastManager
import com.lagradost.cloudstream3.databinding.ActivityMainBinding
import com.lagradost.cloudstream3.databinding.ActivityMainTvBinding
import com.lagradost.cloudstream3.databinding.BottomResultviewPreviewBinding
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.mvvm.safe
import com.lagradost.cloudstream3.mvvm.observe
import com.lagradost.cloudstream3.mvvm.observeNullable
import com.lagradost.cloudstream3.network.initClient
import com.lagradost.cloudstream3.plugins.PluginManager
import com.lagradost.cloudstream3.plugins.PluginManager.___DO_NOT_CALL_FROM_A_PLUGIN_loadAllOnlinePlugins
import com.lagradost.cloudstream3.plugins.PluginManager.loadSinglePlugin
import com.lagradost.cloudstream3.receivers.VideoDownloadRestartReceiver
import com.lagradost.cloudstream3.services.SubscriptionWorkManager
import com.lagradost.cloudstream3.syncproviders.AccountManager
import com.lagradost.cloudstream3.syncproviders.AccountManager.Companion.APP_STRING
import com.lagradost.cloudstream3.syncproviders.AccountManager.Companion.APP_STRING_PLAYER
import com.lagradost.cloudstream3.syncproviders.AccountManager.Companion.APP_STRING_REPO
import com.lagradost.cloudstream3.syncproviders.AccountManager.Companion.APP_STRING_RESUME_WATCHING
import com.lagradost.cloudstream3.syncproviders.AccountManager.Companion.APP_STRING_SEARCH
import com.lagradost.cloudstream3.syncproviders.AccountManager.Companion.APP_STRING_SHARE
import com.lagradost.cloudstream3.syncproviders.AccountManager.Companion.localListApi
import com.lagradost.cloudstream3.syncproviders.SyncAPI
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.SyncWatchType
import com.lagradost.cloudstream3.ui.WatchType
import com.lagradost.cloudstream3.ui.account.AccountHelper.showAccountSelectLinear
import com.lagradost.cloudstream3.ui.download.DOWNLOAD_NAVIGATE_TO
import com.lagradost.cloudstream3.ui.home.HomeViewModel
import com.lagradost.cloudstream3.ui.library.LibraryViewModel
import com.lagradost.cloudstream3.ui.player.BasicLink
import com.lagradost.cloudstream3.ui.player.GeneratorPlayer
import com.lagradost.cloudstream3.ui.player.LinkGenerator
import com.lagradost.cloudstream3.ui.result.LinearListLayout
import com.lagradost.cloudstream3.ui.result.ResultViewModel2
import com.lagradost.cloudstream3.ui.result.START_ACTION_RESUME_LATEST
import com.lagradost.cloudstream3.ui.result.SyncViewModel
import com.lagradost.cloudstream3.ui.search.SearchFragment
import com.lagradost.cloudstream3.ui.search.SearchResultBuilder
import com.lagradost.cloudstream3.ui.settings.extensions.MissaExtensionsConfig
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLandscape
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.ui.settings.Globals.updateTv
import com.lagradost.cloudstream3.ui.settings.SettingsGeneral
import com.lagradost.cloudstream3.ui.setup.HAS_DONE_SETUP_KEY
import com.lagradost.cloudstream3.utils.ApkInstaller
import com.lagradost.cloudstream3.utils.AppContextUtils.getApiDubstatusSettings
import com.lagradost.cloudstream3.utils.AppContextUtils.html
import com.lagradost.cloudstream3.utils.AppContextUtils.isCastApiAvailable
import com.lagradost.cloudstream3.utils.AppContextUtils.isLtr
import com.lagradost.cloudstream3.utils.AppContextUtils.isNetworkAvailable
import com.lagradost.cloudstream3.utils.AppContextUtils.isRtl
import com.lagradost.cloudstream3.utils.AppContextUtils.loadCache
import com.lagradost.cloudstream3.utils.AppContextUtils.loadRepository
import com.lagradost.cloudstream3.utils.AppContextUtils.loadResult
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.utils.AppContextUtils.setDefaultFocus
import com.lagradost.cloudstream3.utils.AppContextUtils.updateHasTrailers
import com.lagradost.cloudstream3.utils.BackPressedCallbackHelper.attachBackPressedCallback
import com.lagradost.cloudstream3.utils.BackPressedCallbackHelper.detachBackPressedCallback
import com.lagradost.cloudstream3.utils.BackupUtils.backup
import com.lagradost.cloudstream3.utils.BackupUtils.setUpBackup
import com.lagradost.cloudstream3.utils.BiometricAuthenticator.BiometricCallback
import com.lagradost.cloudstream3.utils.BiometricAuthenticator.biometricPrompt
import com.lagradost.cloudstream3.utils.BiometricAuthenticator.deviceHasPasswordPinLock
import com.lagradost.cloudstream3.utils.BiometricAuthenticator.isAuthEnabled
import com.lagradost.cloudstream3.utils.BiometricAuthenticator.promptInfo
import com.lagradost.cloudstream3.utils.BiometricAuthenticator.startBiometricAuthentication
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.Coroutines.main
import com.lagradost.cloudstream3.utils.DataStore.getKey
import com.lagradost.cloudstream3.utils.DataStore.setKey
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.DataStoreHelper.accounts
import com.lagradost.cloudstream3.utils.DataStoreHelper.migrateResumeWatching
import com.lagradost.cloudstream3.utils.Event
import com.lagradost.cloudstream3.utils.ImageLoader.loadImage
import com.lagradost.cloudstream3.utils.SingleSelectionHelper.showBottomDialog
import com.lagradost.cloudstream3.utils.SnackbarHelper.showSnackbar
import com.lagradost.cloudstream3.utils.TvChannelUtils
import com.lagradost.cloudstream3.utils.UIHelper.changeStatusBarState
import com.lagradost.cloudstream3.utils.UIHelper.checkWrite
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute
import com.lagradost.cloudstream3.utils.UIHelper.dismissSafe
import com.lagradost.cloudstream3.utils.UIHelper.enableEdgeToEdgeCompat
import com.lagradost.cloudstream3.utils.UIHelper.fixSystemBarsPadding
import com.lagradost.cloudstream3.utils.UIHelper.getResourceColor
import com.lagradost.cloudstream3.utils.UIHelper.hideKeyboard
import com.lagradost.cloudstream3.utils.UIHelper.navigate
import com.lagradost.cloudstream3.utils.UIHelper.requestRW
import com.lagradost.cloudstream3.utils.UIHelper.setNavigationBarColorCompat
import com.lagradost.cloudstream3.utils.UIHelper.showProgress
import com.lagradost.cloudstream3.utils.UIHelper.toPx
import com.lagradost.cloudstream3.utils.USER_PROVIDER_API
import com.lagradost.cloudstream3.utils.USER_SELECTED_HOMEPAGE_API
import com.lagradost.cloudstream3.utils.downloader.DownloadQueueManager
import com.lagradost.cloudstream3.utils.setText
import com.lagradost.cloudstream3.utils.setTextHtml
import com.lagradost.cloudstream3.utils.txt
import com.lagradost.cloudstream4.compose.CloudStreamThemeAppSettings
import com.lagradost.cloudstream4.theme.CloudStreamTheme
import com.lagradost.safefile.SafeFile
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.lang.ref.WeakReference
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.Charset
import com.lagradost.cloudstream3.ui.universe.DirectMusicPlayerManager
import com.lagradost.cloudstream3.ui.universe.DirectRadioPlayerManager
import com.lagradost.cloudstream3.ui.universe.MediaUniverseFragment
import com.lagradost.cloudstream3.ui.universe.MissaMusicProviders
import com.lagradost.cloudstream3.ui.MissaWindowFocusRing
import com.lagradost.cloudstream3.ui.activation.MissaLicenceGate
import com.lagradost.cloudstream3.ui.universe.GamesFragment
import com.lagradost.cloudstream3.ui.universe.MissaDeviceProfile
import com.lagradost.cloudstream3.ui.universe.MissaGames
import com.lagradost.cloudstream3.ui.universe.MissaLiveTv
import com.lagradost.cloudstream3.ui.universe.MissaLogoScreenFragment
import com.lagradost.cloudstream3.ui.universe.MissaTvFocusHelper
import com.lagradost.cloudstream3.ui.universe.MissaUiFactory
import com.lagradost.cloudstream3.ui.universe.MissaUniverseDialogs
import com.lagradost.cloudstream3.ui.universe.MissaUniverses
import com.lagradost.cloudstream3.ui.universe.MusicPlaybackState
import com.lagradost.cloudstream3.ui.universe.RadioOrigin
import com.lagradost.cloudstream3.ui.universe.RadioPlaybackState
import com.lagradost.cloudstream3.ui.universe.UniverseDefinition
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlin.reflect.full.createInstance
import kotlin.system.exitProcess

class MainActivity : AppCompatActivity(), ColorPickerDialogListener, BiometricCallback {
    companion object {
        var activityResultLauncher: ActivityResultLauncher<Intent>? = null

        const val TAG = "MAINACT"
        const val ANIMATED_OUTLINE: Boolean = true

        /** FOCUS-FIX : durée pendant laquelle la pastille cliquée garde le sélecteur vert. */
        private const val CLICK_FOCUS_GUARD_MS = 1800L
        private const val CLICK_FOCUS_MAX_RESTORES = 4
        private val CLICK_FOCUS_CHECK_DELAYS_MS = longArrayOf(120L, 380L, 800L, 1400L)
        var lastError: String? = null

        /** Update lastError variable based on error file, to check if app crashed.
         * Can be called multiple times without changing the lastError variable changing.
         **/
        fun setLastError(context: Context) {
            if (lastError != null) return

            val errorFile = context.filesDir.resolve("last_error")
            if (errorFile.exists() && errorFile.isFile) {
                lastError = errorFile.readText(Charset.defaultCharset())
                errorFile.delete()
            } else {
                lastError = null
            }
        }

        private const val FILE_DELETE_KEY = "FILES_TO_DELETE_KEY"
        const val API_NAME_EXTRA_KEY = "API_NAME_EXTRA_KEY"

        /**
         * Transient files to delete on application exit.
         * Deletes files on onDestroy().
         */
        private var filesToDelete: Set<String>
            // This needs to be persistent because the application may exit without calling onDestroy.
            get() = getKey<Set<String>>(FILE_DELETE_KEY) ?: setOf()
            private set(value) = setKey(FILE_DELETE_KEY, value)

        /**
         * Add file to delete on Exit.
         */
        fun deleteFileOnExit(file: File) {
            filesToDelete = filesToDelete + file.path
        }

        /**
         * Setting this will automatically enter the query in the search
         * next time the search fragment is opened.
         * This variable will clear itself after one use. Null does nothing.
         *
         * This is a very bad solution but I was unable to find a better one.
         **/
        var nextSearchQuery: String? = null

        /**
         * Fires every time a new batch of plugins have been loaded, no guarantee about how often this is run and on which thread
         * Boolean signifies if stuff should be force reloaded (true if force reload, false if reload when necessary).
         *
         * The force reloading are used for plugin development to instantly reload the page on deployWithAdb
         * */
        val afterPluginsLoadedEvent = Event<Boolean>()
        val mainPluginsLoadedEvent =
            Event<Boolean>() // homepage api, used to speed up time to load for homepage
        val afterRepositoryLoadedEvent = Event<Boolean>()

        // kinda shitty solution, but cant com main->home otherwise for popups
        val bookmarksUpdatedEvent = Event<Boolean>()

        /**
         * Used by DataStoreHelper to fully reload home when switching accounts
         */
        val reloadHomeEvent = Event<Boolean>()

        /**
         * Used by DataStoreHelper to fully reload library when switching accounts
         */
        val reloadLibraryEvent = Event<Boolean>()

        /**
         * Used by DataStoreHelper to fully reload Navigation Rail header picture
         */
        val reloadAccountEvent = Event<Boolean>()

        /**
         * @return true if the str has launched an app task (be it successful or not)
         * @param isWebview does not handle providers and opening download page if true. Can still add repos and login.
         * */
        fun handleAppIntentUrl(
            activity: FragmentActivity?,
            str: String?,
            isWebview: Boolean,
            extraArgs: Bundle? = null
        ): Boolean =
            with(activity) {
                // TODO MUCH BETTER HANDLING

                // Invalid URIs can crash
                fun safeURI(uri: String) = safe { URI(uri) }

                if (str != null && this != null) {
                    if (str.startsWith("https://cs.repo")) {
                        val realUrl = "https://" + str.substringAfter("?")
                        println("Repository url: $realUrl")
                        loadRepository(realUrl)
                        return true
                    } else if (str.contains(APP_STRING)) {
                        for (api in AccountManager.allApis) {
                            if (api.isValidRedirectUrl(str)) {
                                ioSafe {
                                    Log.i(TAG, "handleAppIntent $str")
                                    try {
                                        val isSuccessful = api.login(str)
                                        if (isSuccessful) {
                                            Log.i(TAG, "authenticated ${api.name}")
                                        } else {
                                            Log.i(TAG, "failed to authenticate ${api.name}")
                                        }
                                        showToast(
                                            if (isSuccessful) {
                                                txt(R.string.authenticated_user, api.name)
                                            } else {
                                                txt(R.string.authenticated_user_fail, api.name)
                                            }
                                        )
                                    } catch (t: Throwable) {
                                        logError(t)
                                        showToast(
                                            txt(R.string.authenticated_user_fail, api.name)
                                        )
                                    }
                                }
                                return true
                            }
                        }
                        // This specific intent is used for the gradle deployWithAdb
                        // https://github.com/recloudstream/gradle/blob/master/src/main/kotlin/com/lagradost/cloudstream3/gradle/tasks/DeployWithAdbTask.kt#L46
                        if (str == "$APP_STRING:") {
                            ioSafe {
                                PluginManager.___DO_NOT_CALL_FROM_A_PLUGIN_hotReloadAllLocalPlugins(
                                    activity
                                )
                            }
                        }
                    } else if (safeURI(str)?.scheme == APP_STRING_REPO) {
                        val url = str.replaceFirst(APP_STRING_REPO, "https")
                        loadRepository(url)
                        return true
                    } else if (safeURI(str)?.scheme == APP_STRING_SEARCH) {
                        val query = str.substringAfter("$APP_STRING_SEARCH://")
                        nextSearchQuery =
                            try {
                                URLDecoder.decode(query, "UTF-8")
                            } catch (t: Throwable) {
                                logError(t)
                                query
                            }
                        // Use both navigation views to support both layouts.
                        // It might be better to use the QuickSearch.
                        activity?.findViewById<BottomNavigationView>(R.id.nav_view)?.selectedItemId =
                            R.id.navigation_search
                        activity?.findViewById<NavigationRailView>(R.id.nav_rail_view)?.selectedItemId =
                            R.id.navigation_search
                    } else if (safeURI(str)?.scheme == APP_STRING_PLAYER) {
                        val uri = str.toUri()
                        val name = uri.getQueryParameter("name")
                        val url = URLDecoder.decode(uri.authority, "UTF-8")

                        navigate(
                            R.id.global_to_navigation_player,
                            GeneratorPlayer.newInstance(
                                LinkGenerator(
                                    listOf(BasicLink(url, name)),
                                    extract = true,
                                    id = url.hashCode()
                                ), 0
                            )
                        )
                    } else if (safeURI(str)?.scheme == APP_STRING_RESUME_WATCHING) {
                        val id =
                            str.substringAfter("$APP_STRING_RESUME_WATCHING://").toIntOrNull()
                                ?: return false
                        ioSafe {
                            val resumeWatchingCard =
                                HomeViewModel.getResumeWatching()?.firstOrNull { it.id == id }
                                    ?: return@ioSafe
                            activity.loadSearchResult(
                                resumeWatchingCard,
                                START_ACTION_RESUME_LATEST
                            )
                        }
                    } else if (str.startsWith(APP_STRING_SHARE)) {
                        try {
                            val data = str.substringAfter("$APP_STRING_SHARE:")
                            val parts = data.split("?", limit = 2)
                            loadResult(
                                String(base64DecodeArray(parts[1]), Charsets.UTF_8),
                                String(base64DecodeArray(parts[0]), Charsets.UTF_8),
                                ""
                            )
                            return true
                        } catch (e: Exception) {
                            showToast("Invalid Uri", Toast.LENGTH_SHORT)
                            return false
                        }
                    } else if (!isWebview) {
                        if (str.startsWith(DOWNLOAD_NAVIGATE_TO)) {
                            this.navigate(R.id.navigation_downloads)
                            return true
                        } else {
                            val apiName = extraArgs?.getString(API_NAME_EXTRA_KEY)
                                ?.takeIf { it.isNotBlank() }
                            // if provided, try to match the api name instead of the api url
                            // this is in order to also support providers that use JSON dataUrls
                            // for example
                            if (apiName != null) {
                                loadResult(str, apiName, "")
                                return true
                            }

                            val matchedApi = apis.filter { str.startsWith(it.mainUrl) }.firstOrNull()
                            if (matchedApi != null) {
                                loadResult(str, matchedApi.name, "")
                                return true
                            }
                        }
                    }
                }
                return false
            }


        fun centerView(view: View?) {
            if (view == null) return
            try {
                Log.v(TAG, "centerView: $view")
                val r = Rect(0, 0, 0, 0)
                view.getDrawingRect(r)
                val x = r.centerX()
                val y = r.centerY()
                val dx = r.width() / 2 //screenWidth / 2
                val dy = screenHeight / 2
                val r2 = Rect(x - dx, y - dy, x + dx, y + dy)
                view.requestRectangleOnScreen(r2, false)
                // TvFocus.current =TvFocus.current.copy(y=y.toFloat())
            } catch (_: Throwable) {
            }
        }
    }


    var lastPopup: SearchResponse? = null
    var lastPopupJob: Job? = null
    fun loadPopup(result: SearchResponse, load: Boolean = true) {
        lastPopup = result
        val syncName = syncViewModel.syncName(result.apiName)

        // based on apiName we decide on if it is a local list or not, this is because
        // we want to show a bit of extra UI to sync apis
        if (result is SyncAPI.LibraryItem && syncName != null) {
            isLocalList = false
            syncViewModel.setSync(syncName, result.syncId)
            syncViewModel.updateMetaAndUser()
        } else {
            isLocalList = true
            syncViewModel.clear()
        }

        lastPopupJob?.cancel()
        lastPopupJob = if (load) {
            viewModel.load(
                this, result.url, result.apiName, false, if (getApiDubstatusSettings()
                        .contains(DubStatus.Dubbed)
                ) DubStatus.Dubbed else DubStatus.Subbed, null
            )
        } else {
            viewModel.loadSmall(result)
        }
    }

    override fun onColorSelected(dialogId: Int, color: Int) {
        onColorSelectedEvent.invoke(Pair(dialogId, color))
    }

    override fun onDialogDismissed(dialogId: Int) {
        onDialogDismissedEvent.invoke(dialogId)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateLocale() // android fucks me by chaining lang when rotating the phone
        updateTheme(this) // Update if system theme

        val navHostFragment =
            supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        navHostFragment.navController.currentDestination?.let { updateNavBar(it) }
    }

    /**
     * AUDIT H5, corrected: every optional field stays at the END of the constructor.
     * `shortTitleRes` had been inserted between `titleRes` and `iconRes`, and the utility
     * entries below are built positionally - so the third argument, a drawable, silently
     * landed in `shortTitleRes` and left `iconRes` null. The four utility buttons then
     * rendered as empty pills: no crash, no warning, just a row of icons that vanished.
     * Optional fields go last, and the utility entries now name their arguments.
     */
    private data class TopNavigationEntry(
        @IdRes val destinationId: Int,
        val titleRes: Int,
        val iconRes: Int? = null,
        val familyGroup: Int = 0,
        val shortTitleRes: Int? = null
    )

    private val universeNavigationEntries by lazy {
        MissaUniverses.NAVIGATION_UNIVERSES.map { uni ->
            TopNavigationEntry(
                destinationId = uni.destinationId,
                titleRes = uni.titleRes,
                shortTitleRes = uni.shortTitleRes,
                iconRes = uni.iconRes,
                familyGroup = uni.familyGroup
            )
        }
    }

    private val utilityNavigationEntries by lazy {
        listOf(
            // AUDIT H6: the row used to mix two icon families - search and download are
            // stroke glyphs on an 850px canvas with a 60 stroke, library and settings are
            // filled glyphs on a 960px canvas. The stroked ones looked thinner and smaller,
            // so the utility row uses heavier variants of them (missa_util_*) and one
            // uniform icon size.
            TopNavigationEntry(
                destinationId = R.id.navigation_search,
                titleRes = R.string.title_search,
                iconRes = R.drawable.missa_util_search
            ),
            TopNavigationEntry(
                destinationId = R.id.navigation_library,
                titleRes = R.string.library,
                iconRes = R.drawable.library_icon_selector
            ),
            TopNavigationEntry(
                destinationId = R.id.navigation_downloads,
                titleRes = R.string.title_downloads,
                iconRes = R.drawable.missa_util_download
            ),
            TopNavigationEntry(
                destinationId = R.id.navigation_settings,
                titleRes = R.string.title_settings,
                iconRes = R.drawable.settings_icon_selector
            ),
        )
    }

    private val universeButtonByDestId = LinkedHashMap<Int, MaterialButton>()
    private var activeTopUniverseButton: MaterialButton? = null
    private var topBarEntryGuardInstalled = false
    private var mobileBrandCollapsed = false

    fun navigateToUniverseWithParentalGuard(definition: UniverseDefinition) {
        val navHost = supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment ?: return
        navigateTopLevelDestination(navHost.navController, definition.destinationId)
    }

    /** Keeps mobile brand header height stable during vertical scroll so Hero banner never jumps or stalls (NAV-05). */
    /**
     * 4.9.5 : menu principal en colonne à gauche au lieu de la barre du bas — téléphone à
     * l'horizontale (moins de 480 dp de haut) ou écran très large (grande tablette).
     */
    fun useSideRail(): Boolean {
        if (isLayout(TV or EMULATOR)) return false
        val cfg = resources.configuration
        val landscapeCompact = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE && cfg.screenHeightDp in 1 until 480
        return landscapeCompact || cfg.screenWidthDp >= 840
    }

    fun onMissaContentScrolled(dy: Int, atTop: Boolean) {
        if (isLayout(TV or EMULATOR)) return
        if (useSideRail()) return
        val brandRow = binding?.missaMobileBrandRow ?: return
        if (mobileBrandCollapsed) {
            mobileBrandCollapsed = false
            brandRow.isVisible = true
        }
    }

    private fun navigateTopLevelDestination(navController: NavController, destinationId: Int) {
        val currentDestId = navController.currentDestination?.id
        if (currentDestId == destinationId) return

        // Parental PIN guard when leaving Kids universe while locked (TRUST-01)
        if (currentDestId == R.id.navigation_universe_kids &&
            destinationId != R.id.navigation_universe_kids &&
            MissaUiFactory.isKidsModeLocked()
        ) {
            MissaUniverseDialogs.showKidsPinDialog(this, unlockOnly = true) { unlocked ->
                if (unlocked) {
                    performTopLevelNavigation(navController, destinationId)
                }
            }
            return
        }
        performTopLevelNavigation(navController, destinationId)
    }

    private fun performTopLevelNavigation(navController: NavController, destinationId: Int) {
        if (navController.currentDestination?.id == destinationId) return
        mobileBrandCollapsed = false
        if (!isLayout(TV or EMULATOR)) {
            binding?.missaMobileBrandRow?.isVisible = !useSideRail() &&
                universeNavigationEntries.any { it.destinationId == destinationId }
        }
        val isHomeReset = destinationId == R.id.navigation_home
        val options = NavOptions.Builder()
            .setLaunchSingleTop(true)
            .setRestoreState(!isHomeReset)
            .setEnterAnim(R.anim.enter_anim)
            .setExitAnim(R.anim.exit_anim)
            .setPopEnterAnim(R.anim.pop_enter)
            .setPopExitAnim(R.anim.pop_exit)
            .setPopUpTo(
                navController.graph.findStartDestination().id,
                inclusive = false,
                saveState = !isHomeReset
            )
            .build()
        runCatching { navController.navigate(destinationId, null, options) }
            .onFailure { logError(it) }
    }

    private fun focusCurrentDestinationContent(sourceView: View? = null): Boolean {
        val navHostView = binding?.navHostFragment
        if (sourceView != null && navHostView != null && navHostView.isShown) {
            MissaTvFocusHelper.findAdjacentFocusableInContainer(
                container = navHostView,
                sourceView = sourceView,
                direction = View.FOCUS_DOWN
            )?.let { adjacent ->
                if (adjacent.requestFocus()) return true
            }
        }
        val navHost = supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
        val currentFragment = navHost?.childFragmentManager?.primaryNavigationFragment
        return when (currentFragment) {
            is MediaUniverseFragment -> currentFragment.requestPrimaryContentFocus(sourceView)
            is GamesFragment -> currentFragment.requestPrimaryContentFocus()
            is MissaLogoScreenFragment -> currentFragment.requestPrimaryContentFocus()
            else -> navHostView?.requestFocus() == true
        }
    }

    private fun focusAdjacentAboveMiniPlayer(sourceView: View): Boolean {
        val navHostView = binding?.navHostFragment ?: return false
        if (navHostView.isShown) {
            MissaTvFocusHelper.findAdjacentFocusableInContainer(
                container = navHostView,
                sourceView = sourceView,
                direction = View.FOCUS_UP
            )?.let { adjacent ->
                if (adjacent.requestFocus()) return true
            }
        }
        return focusCurrentDestinationContent(sourceView)
    }

    /**
     * AUDIT H3: the strip used to be built with whatever locale the Activity had at that
     * moment. On a first launch the setup language screen writes the preference AFTER
     * [setupTopNavigation] has run, so the pills kept the device language while the
     * fragments - created later - read the application language. Resolve the labels against
     * the stored preference explicitly instead of trusting the current resources.
     */
    private fun localizedString(resId: Int): String {
        val tag = runCatching {
            PreferenceManager.getDefaultSharedPreferences(this)
                .getString(getString(R.string.locale_key), null)
        }.getOrNull()
        if (tag.isNullOrBlank()) return getString(resId)
        return runCatching {
            val config = Configuration(resources.configuration)
            config.setLocale(Locale.forLanguageTag(tag))
            createConfigurationContext(config).getString(resId)
        }.getOrDefault(getString(resId))
    }

    /** AUDIT H3: locale the strip was last built with, so a change can trigger a rebuild. */
    private var stripLocaleTag: String? = null

    private fun currentLocalePreferenceTag(): String? =
        runCatching {
            PreferenceManager.getDefaultSharedPreferences(this)
                .getString(getString(R.string.locale_key), null)
        }.getOrNull()

    // ---------------------------------------------------------------------------------
    // FOCUS-FIX (sélecteur vert) : quand on clique une pastille à la télécommande, le
    // contenu se re-dessine (navigation, nouvelle catégorie, DiffUtil...). Si la vue qui
    // avait le focus est détachée ou recyclée pendant ce rendu, Android rend le focus au
    // PREMIER élément focusable de la fenêtre, c'est-à-dire la pastille « Accueil » collée
    // au logo MISSA TV : le sélecteur vert « revient au logo ». Un fragment qui restaure
    // son propre focus (NAV-02) peut aussi le voler juste après le clic.
    // On mémorise donc la pastille cliquée et, tant que l'utilisateur n'a pas bougé la
    // croix directionnelle, on lui rend le focus si quelqu'un d'autre le prend.
    // ---------------------------------------------------------------------------------
    private var clickFocusAnchor: WeakReference<View>? = null
    private var clickFocusAnchorParent: WeakReference<ViewGroup>? = null
    private var clickFocusAnchorLabel: String? = null
    private var clickFocusAnchorUptime: Long = 0L
    private var clickFocusRestoreCount: Int = 0
    private val clickFocusCheckRunnable = Runnable { enforceClickFocusAnchor(null) }

    /**
     * Retour pendant la garde : l'utilisateur reprend la main, on arrête de garder le focus.
     * Passe par OnBackPressedDispatcher (et non par KEYCODE_BACK) pour rester compatible avec
     * le retour prédictif d'Android 16+, où le geste retour n'envoie plus de KEYCODE_BACK.
     * Le rappel n'est actif que pendant la garde ; il libère la garde puis rend le retour
     * au rappel suivant (navigation, fragment ou activité), sans rien consommer d'autre.
     */
    private val clickFocusBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            clearClickFocusGuard()
            onBackPressedDispatcher.onBackPressed()
        }
    }

    private fun isPillFocusAnchorCandidate(view: View?): Boolean {
        if (view !is MaterialButton) return false
        if (view.tag == "missa_pill") return true
        return (view.parent as? View)?.id == R.id.missa_utility_actions
    }

    private fun armClickFocusGuard(focused: View?) {
        if (!isPillFocusAnchorCandidate(focused)) {
            clearClickFocusGuard()
            return
        }
        val pill = focused as MaterialButton
        clickFocusAnchor = WeakReference(pill)
        clickFocusAnchorParent = WeakReference(pill.parent as? ViewGroup)
        clickFocusAnchorLabel = pill.text?.toString()?.takeIf { it.isNotBlank() }
            ?: pill.contentDescription?.toString()
        clickFocusAnchorUptime = SystemClock.uptimeMillis()
        clickFocusRestoreCount = 0
        // Ré-enregistré à chaque clic pour passer avant les rappels ajoutés depuis
        // (le dernier ajouté est servi en premier, ex. celui de la navigation).
        clickFocusBackCallback.remove()
        clickFocusBackCallback.isEnabled = true
        onBackPressedDispatcher.addCallback(clickFocusBackCallback)
        val root = binding?.root ?: return
        root.removeCallbacks(clickFocusCheckRunnable)
        // Le rendu est asynchrone (coalescence 70 ms + projection + DiffUtil + transition de
        // fragment) : on vérifie à plusieurs reprises pendant la fenêtre de garde.
        for (delay in CLICK_FOCUS_CHECK_DELAYS_MS) {
            root.postDelayed(clickFocusCheckRunnable, delay)
        }
    }

    private fun clearClickFocusGuard() {
        clickFocusBackCallback.isEnabled = false
        clickFocusBackCallback.remove()
        clickFocusAnchor = null
        clickFocusAnchorParent = null
        clickFocusAnchorLabel = null
        binding?.root?.removeCallbacks(clickFocusCheckRunnable)
    }

    private fun isUsableFocusTarget(view: View?): Boolean =
        view != null && view.isAttachedToWindow && view.isShown && view.isFocusable && view.isEnabled

    /** Retrouve la pastille cliquée, même si RecyclerView l'a remplacée par un nouveau ViewHolder. */
    private fun resolveClickFocusAnchor(): View? {
        val direct = clickFocusAnchor?.get()
        if (isUsableFocusTarget(direct)) return direct
        val parent = clickFocusAnchorParent?.get() ?: return null
        if (!parent.isAttachedToWindow || !parent.isShown) return null
        val label = clickFocusAnchorLabel ?: return null
        return parent.children.firstOrNull { child ->
            child is MaterialButton && isUsableFocusTarget(child) &&
                (child.text?.toString() == label || child.contentDescription?.toString() == label)
        }
    }

    private fun enforceClickFocusAnchor(newFocus: View?) {
        if (clickFocusAnchor == null) return
        val elapsed = SystemClock.uptimeMillis() - clickFocusAnchorUptime
        if (elapsed > CLICK_FOCUS_GUARD_MS || clickFocusRestoreCount >= CLICK_FOCUS_MAX_RESTORES) {
            clearClickFocusGuard()
            return
        }
        val anchor = resolveClickFocusAnchor() ?: return
        val focusedNow = newFocus ?: currentFocus
        if (focusedNow === anchor) return
        clickFocusRestoreCount++
        // Mise à jour de la référence si le ViewHolder a changé.
        clickFocusAnchor = WeakReference(anchor)
        anchor.post {
            if (clickFocusAnchor != null && !anchor.isFocused && isUsableFocusTarget(anchor)) {
                anchor.requestFocus()
            }
        }
    }

    // ---------------------------------------------------------------------------------
    // FOCUS-FIX 2 : saut involontaire vers le haut. Quand la vignette focalisée est retirée
    // de l'écran pendant un rafraîchissement (chargement d'une extension, état radio/musique,
    // rangée re-rendue), Android pose le sélecteur sur la première pastille du ruban, contre le
    // logo. On retient donc en continu où était le sélecteur dans le contenu, et si ce saut se
    // produit sans que l'utilisateur l'ait demandé, on le remet au même endroit.
    // ---------------------------------------------------------------------------------
    private var lastContentFocusRail: WeakReference<RecyclerView>? = null
    private var lastContentFocusPosition: Int = RecyclerView.NO_POSITION
    private var lastContentFocusDestId: Int? = null

    private fun currentNavDestinationId(): Int? =
        (supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment)
            ?.navController?.currentDestination?.id

    private fun rememberContentFocus(view: View) {
        val navHost = binding?.navHostFragment ?: return
        if (!isViewDescendantOf(view, navHost)) return
        lastContentFocusDestId = currentNavDestinationId()
        var child: View = view
        var parent = view.parent
        while (parent is View) {
            if (parent is RecyclerView) {
                val pos = parent.getChildAdapterPosition(child)
                if (pos != RecyclerView.NO_POSITION) {
                    lastContentFocusRail = WeakReference(parent)
                    lastContentFocusPosition = pos
                }
                return
            }
            if (parent === navHost) break
            child = parent
            parent = parent.parent
        }
        lastContentFocusRail = null
        lastContentFocusPosition = RecyclerView.NO_POSITION
    }

    private fun firstFocusableIn(view: View): View? {
        if (view.isFocusable && view.isShown) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                firstFocusableIn(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun recoverInvoluntaryFocusJump(oldFocus: View?, newFocus: View?): Boolean {
        if (oldFocus == null || newFocus == null) return false
        // Un déplacement normal (flèche, retour) laisse l'ancienne vue attachée.
        if (oldFocus.isAttachedToWindow) return false
        if (clickFocusAnchor != null) return false
        val topShell = binding?.missaTopShell ?: return false
        if (!isViewDescendantOf(newFocus, topShell)) return false
        // On a changé d'écran (ouverture d'une fiche, du lecteur...) : rien à restaurer.
        val destId = currentNavDestinationId()
        if (destId == null || destId != lastContentFocusDestId) return false
        newFocus.post { restoreContentFocusAfterJump(destId, attempt = 0) }
        return true
    }

    private fun restoreContentFocusAfterJump(destId: Int, attempt: Int) {
        if (currentNavDestinationId() != destId) return
        // L'utilisateur a déjà bougé depuis la pastille : on ne lui reprend pas la main.
        val focused = currentFocus
        val topShell = binding?.missaTopShell
        if (focused != null && topShell != null && !isViewDescendantOf(focused, topShell)) return
        val rail = lastContentFocusRail?.get()
        if (rail != null && rail.isAttachedToWindow && rail.isShown) {
            val count = rail.adapter?.itemCount ?: 0
            if (count > 0) {
                val pos = lastContentFocusPosition.coerceIn(0, count - 1)
                val target = rail.findViewHolderForAdapterPosition(pos)?.itemView
                if (target != null) {
                    if (firstFocusableIn(target)?.requestFocus() == true) return
                } else if (attempt < 3) {
                    rail.scrollToPosition(pos)
                    rail.post { restoreContentFocusAfterJump(destId, attempt + 1) }
                    return
                }
            }
        }
        // La rangée elle-même a été remplacée : on laisse l'univers reposer le sélecteur
        // sur la rangée mémorisée (NAV-02).
        val navHost = supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
        when (val fragment = navHost?.childFragmentManager?.primaryNavigationFragment) {
            is MediaUniverseFragment -> fragment.requestPrimaryContentFocus()
            is GamesFragment -> fragment.requestPrimaryContentFocus()
            is MissaLogoScreenFragment -> fragment.requestPrimaryContentFocus()
        }
    }

    private val clickFocusGuardListener = ViewTreeObserver.OnGlobalFocusChangeListener { oldFocus, newFocus ->
        if (newFocus != null) rememberContentFocus(newFocus)
        if (!recoverInvoluntaryFocusJump(oldFocus, newFocus)) {
            enforceClickFocusAnchor(newFocus)
        }
    }

    /**
     * Le focus a disparu (vue détachée/masquée) : au lieu de laisser Android le rendre au
     * premier élément de l'écran (la pastille à côté du logo), on le rend à la pastille cliquée,
     * au dernier élément focalisé encore visible, ou à la pastille de l'univers actif.
     */
    private fun recoverLostTvFocus(): Boolean {
        val focused = currentFocus
        if (focused != null && focused.isAttachedToWindow && focused.isShown) return false
        val candidate = resolveClickFocusAnchor()
            ?: TvFocus.lastFocus.get()?.takeIf { isUsableFocusTarget(it) }
            ?: activeTopUniverseButton?.takeIf { isUsableFocusTarget(it) }
            ?: return false
        return candidate.requestFocus()
    }

    /**
     * AUDIT H3bis: scrolls the strip so [view] sits in the middle of the visible window.
     * The TV focus ring is a separate foreground view (MainActivity.TvFocus) that is not
     * faded with the strip, so a pill parked under the fading edge looked cut in half.
     */
    private fun centerPillInStrip(scroll: android.widget.HorizontalScrollView?, view: View) {
        val sv = scroll ?: return
        val maxScroll = ((sv.getChildAt(0)?.width ?: 0) - sv.width).coerceAtLeast(0)
        val targetX = (view.left + view.width / 2 - sv.width / 2).coerceIn(0, maxScroll)
        sv.smoothScrollTo(targetX, 0)
    }

    private fun setupTopNavigation(navController: NavController) {
        val universeContainer = binding?.root?.findViewById<LinearLayout>(R.id.tv_top_navigation_items)
            ?: return
        val topScroll = binding?.root?.findViewById<android.widget.HorizontalScrollView>(R.id.tv_top_navigation)
        val utilityContainer = binding?.root?.findViewById<LinearLayout>(R.id.missa_utility_actions)
        val isTvMode = isLayout(TV or EMULATOR)

        stripLocaleTag = currentLocalePreferenceTag()
        binding?.missaMobileBrandRow?.isVisible = !isTvMode
        binding?.missaTvBrandGroup?.isVisible = isTvMode
        utilityContainer?.isVisible = isTvMode

        universeContainer.removeAllViews()
        utilityContainer?.removeAllViews()
        universeButtonByDestId.clear()

        val allTopButtons = ArrayList<MaterialButton>()
        var previousFamilyGroup: Int? = null

        universeNavigationEntries.forEach { entry ->
            // Family separator between [Accueil] | [Films..Enfants] | [TV Sports] | [Podcasts Radio] | [Jeux] (NAV-01)
            if (previousFamilyGroup != null && previousFamilyGroup != entry.familyGroup) {
                universeContainer.addView(MissaUiFactory.createStripFamilyDivider(this))
            }
            previousFamilyGroup = entry.familyGroup

            val button = MissaUiFactory.createPillButton(
                context = this,
                label = localizedString(entry.shortTitleRes ?: entry.titleRes),
                selected = false,
                iconRes = entry.iconRes ?: 0,
                marginEndDp = 6
            ) {
                navigateTopLevelDestination(navController, entry.destinationId)
            }.apply {
                id = View.generateViewId()
                tag = "missa_pill"
                isFocusable = isTvMode
                isFocusableInTouchMode = false
                if (isTvMode) {
                    setOnFocusChangeListener { v, hasFocus ->
                        // 4.9.5 (audit TV) : style recalculé à chaque entrée ET sortie du
                        // curseur (sinon un onglet restait surligné après son passage).
                        (v as? MaterialButton)?.let { MissaUiFactory.stylePillSelection(it, it.isSelected, hasFocus) }
                        if (hasFocus) centerPillInStrip(topScroll, v)
                    }
                    setOnKeyListener { v, keyCode, event ->
                        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN) {
                            focusCurrentDestinationContent(v)
                        } else {
                            false
                        }
                    }
                }
            }
            universeContainer.addView(button)
            universeButtonByDestId[entry.destinationId] = button
            allTopButtons.add(button)
        }


        if (isTvMode && utilityContainer != null) {
            utilityContainer.addView(MissaUiFactory.createStripFamilyDivider(this))

            utilityNavigationEntries.forEach { entry ->
                // A utility pill without an icon renders as an empty oval: no crash, no
                // warning, just a row of glyphs that silently vanished. Shout if that
                // ever happens again instead of shipping an invisible button.
                if (entry.iconRes == null) {
                    Log.w("MissaNav", "Utility entry ${entry.destinationId} has no icon")
                }
                val utilBtn = MissaUiFactory.createPillButton(
                    context = this,
                    label = "",
                    selected = false,
                    iconRes = entry.iconRes ?: 0,
                    marginEndDp = 4
                ) {
                    navigateTopLevelDestination(navController, entry.destinationId)
                }.apply {
                    id = View.generateViewId()
                    tag = entry.destinationId
                    contentDescription = localizedString(entry.titleRes)
                    iconPadding = 0
                    // AUDIT H6, corrected: these buttons carry an icon and no label.
                    // ICON_GRAVITY_TEXT_START is the one that centres the glyph: MaterialButton
                    // positions the compound drawable against the text box, and with an empty
                    // label that box is zero-wide, so the icon lands in the middle of the 44dp
                    // target. ICON_GRAVITY_START pins it against the left edge instead. The
                    // size and the height stay the pill's own - 16dp glyph, 52dp tall on TV
                    // (48dp elsewhere) - so the row keeps the optical weight and the baseline
                    // of the nav pills next to it.
                    iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                    minWidth = dp(44)
                    minimumWidth = dp(44)
                    setPadding(0, 0, 0, 0)
                    isFocusable = true
                    isFocusableInTouchMode = false
                    setOnFocusChangeListener { v, hasFocus ->
                        (v as? MaterialButton)?.let { MissaUiFactory.stylePillSelection(it, it.isSelected, hasFocus) }
                    }
                    setOnKeyListener { v, keyCode, event ->
                        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN) {
                            focusCurrentDestinationContent(v)
                        } else {
                            false
                        }
                    }
                }
                utilityContainer.addView(utilBtn)
                allTopButtons.add(utilBtn)
            }
        }

        // 4.9.5 (audit TV) : en remontant du contenu vers la barre, le curseur tombait sur
        // l'onglet le plus proche (et l'onglet actif sortait de l'écran). Il arrive maintenant
        // toujours sur l'onglet actif ; ensuite Gauche/Droite parcourent les onglets.
        if (isTvMode && !topBarEntryGuardInstalled) {
            val shell = binding?.missaTopShell
            binding?.root?.viewTreeObserver?.addOnGlobalFocusChangeListener { oldFocus, newFocus ->
                if (shell == null || newFocus == null || oldFocus == null) return@addOnGlobalFocusChangeListener
                if (newFocus.tag != "missa_pill") return@addOnGlobalFocusChangeListener
                if (isViewDescendantOf(oldFocus, shell)) return@addOnGlobalFocusChangeListener
                if (!isViewDescendantOf(newFocus, shell)) return@addOnGlobalFocusChangeListener
                val active = activeTopUniverseButton ?: return@addOnGlobalFocusChangeListener
                if (active !== newFocus && active.isShown && active.tag == "missa_pill") {
                    newFocus.post { active.requestFocus() }
                }
            }
            topBarEntryGuardInstalled = true
        }

        if (isTvMode) {
            for (index in allTopButtons.indices) {
                val button = allTopButtons[index]
                button.nextFocusLeftId = if (index == 0) button.id else allTopButtons[index - 1].id
                button.nextFocusRightId = if (index == allTopButtons.lastIndex) button.id else allTopButtons[index + 1].id
                button.nextFocusUpId = button.id
            }
        }
    }

    private fun setupPersistentRadioMiniPlayer(navController: NavController) {
        val bar = binding?.missaRadioMiniPlayer ?: return
        val infoCell = binding?.missaMiniRadioInfo
        val prevBtn = binding?.missaMiniRadioPrev
        val playPauseBtn = binding?.missaMiniRadioPlayPause
        val nextBtn = binding?.missaMiniRadioNext
        val stopBtn = binding?.missaMiniRadioStop

        bar.isFocusable = false
        bar.isClickable = false
        bar.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS

        val openAudioUniverse = View.OnClickListener {
            val isMusicActive = DirectMusicPlayerManager.state.value?.track != null
            val targetDest = if (isMusicActive) {
                R.id.navigation_universe_music
            } else {
                R.id.navigation_universe_radio
            }
            navigateTopLevelDestination(navController, targetDest)
        }
        infoCell?.setOnClickListener(openAudioUniverse)

        prevBtn?.setOnClickListener {
            if (DirectMusicPlayerManager.state.value?.track != null) {
                DirectMusicPlayerManager.previousTrack(this)
            } else {
                DirectRadioPlayerManager.previousStation(this)
            }
        }
        playPauseBtn?.setOnClickListener {
            if (DirectMusicPlayerManager.state.value?.track != null) {
                DirectMusicPlayerManager.togglePlayPause(this)
            } else {
                DirectRadioPlayerManager.togglePlayPause(this)
            }
        }
        nextBtn?.setOnClickListener {
            if (DirectMusicPlayerManager.state.value?.track != null) {
                DirectMusicPlayerManager.nextTrack(this)
            } else {
                DirectRadioPlayerManager.nextStation(this)
            }
        }
        stopBtn?.setOnClickListener { v ->
            if (v.hasFocus()) {
                focusAdjacentAboveMiniPlayer(v)
            }
            if (DirectMusicPlayerManager.state.value?.track != null) {
                DirectMusicPlayerManager.stop()
            } else {
                DirectRadioPlayerManager.stop()
            }
        }

        val miniControls = listOfNotNull(infoCell, prevBtn, playPauseBtn, nextBtn, stopBtn)
        val upEscapeListener = View.OnKeyListener { v, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                focusAdjacentAboveMiniPlayer(v)
            } else {
                false
            }
        }
        for (i in miniControls.indices) {
            val ctrl = miniControls[i]
            ctrl.isFocusable = true
            ctrl.nextFocusLeftId = if (i == 0) ctrl.id else miniControls[i - 1].id
            ctrl.nextFocusRightId = if (i == miniControls.lastIndex) ctrl.id else miniControls[i + 1].id
            ctrl.nextFocusDownId = ctrl.id
            ctrl.setOnKeyListener(upEscapeListener)
        }

        DirectRadioPlayerManager.state.observe(this) { radioState ->
            renderPersistentAudioMiniPlayer(
                radioState = radioState,
                musicState = DirectMusicPlayerManager.state.value,
                currentDestId = navController.currentDestination?.id
            )
        }
        DirectMusicPlayerManager.state.observe(this) { musicState ->
            renderPersistentAudioMiniPlayer(
                radioState = DirectRadioPlayerManager.state.value,
                musicState = musicState,
                currentDestId = navController.currentDestination?.id
            )
        }
    }

    private fun renderPersistentAudioMiniPlayer(
        radioState: RadioPlaybackState?,
        musicState: MusicPlaybackState?,
        currentDestId: Int?
    ) {
        val bar = binding?.missaRadioMiniPlayer ?: return
        val tr = musicState?.track
        if (tr != null) {
            // Musiques et Podcasts ont chacun leur lecteur dans la page : pas de mini-lecteur en
            // double, et jamais le lecteur de l'autre univers (un podcast dans Musiques, etc.).
            val hideOnScreen = currentDestId == R.id.navigation_player ||
                currentDestId == R.id.navigation_universe_music ||
                currentDestId == R.id.navigation_universe_podcasts
            bar.isVisible = !hideOnScreen
            if (hideOnScreen) return

            val musicArtwork = tr.artworkUrl?.takeIf { it.isNotBlank() }
            val miniArtwork = binding?.missaMiniRadioArt
            if (musicArtwork == null) miniArtwork?.setImageResource(R.drawable.ic_missa_music)
            else miniArtwork?.loadImage(musicArtwork)

            binding?.missaMiniRadioTitle?.text = tr.displayLabel()
            binding?.missaMiniRadioStatus?.text = when {
                musicState.hasError -> getString(R.string.universe_music_error, tr.title)
                musicState.isBuffering -> getString(R.string.universe_music_buffering, tr.title)
                musicState.isPlaying -> getString(R.string.universe_music_playing, tr.providerName)
                else -> getString(R.string.universe_music_paused, tr.title)
            }
            binding?.missaMiniRadioPlayPause?.setIconResource(
                if (musicState.isPlaying) R.drawable.ic_baseline_pause_24
                else R.drawable.ic_baseline_play_arrow_24
            )
            return
        }

        val st = radioState?.station
        // Les écrans Radio et TV en direct n'ont plus de lecteur intégré : le mini-lecteur
        // reste visible partout, sauf dans le lecteur vidéo plein écran.
        val hideOnScreen = currentDestId == R.id.navigation_player
        bar.isVisible = st != null && !hideOnScreen
        if (st == null || hideOnScreen) return

        val radioLogos = (listOfNotNull(st.logoUrl) + st.logoFallbackUrls).filter { it.isNotBlank() }.distinct()
        binding?.missaMiniRadioArt?.let { loadMiniRadioLogo(it, st.id, radioLogos, 0) }

        binding?.missaMiniRadioTitle?.text = st.name
        binding?.missaMiniRadioStatus?.text = when {
            radioState.hasError -> getString(R.string.universe_radio_error, st.name)
            radioState.isBuffering -> getString(R.string.universe_radio_buffering, st.name)
            radioState.isPlaying -> getString(
                R.string.universe_radio_playing,
                RadioOrigin.displayLabel(st.country, this)
            )
            else -> getString(R.string.universe_radio_paused, st.name)
        }
        binding?.missaMiniRadioPlayPause?.setIconResource(
            if (radioState.isPlaying) R.drawable.ic_baseline_pause_24
            else R.drawable.ic_baseline_play_arrow_24
        )
    }

    private fun selectedTopNavigationId(destinationId: Int): Int {
        val directUniverse = universeNavigationEntries.firstOrNull { it.destinationId == destinationId }?.destinationId
        if (directUniverse != null) return directUniverse
        val directUtility = utilityNavigationEntries.firstOrNull { it.destinationId == destinationId }?.destinationId
        if (directUtility != null) return directUtility
        return when (destinationId) {
            R.id.navigation_download_child, R.id.navigation_download_queue -> R.id.navigation_downloads
            R.id.navigation_subtitles,
            R.id.navigation_chrome_subtitles,
            R.id.navigation_settings_player,
            R.id.navigation_settings_updates,
            R.id.navigation_settings_ui,
            R.id.navigation_settings_account,
            R.id.navigation_settings_providers,
            R.id.navigation_settings_general,
            R.id.navigation_settings_extensions,
            R.id.navigation_settings_plugins,
            R.id.navigation_test_providers -> R.id.navigation_settings
            R.id.navigation_sports_streams -> R.id.navigation_universe_sports
            else -> R.id.navigation_home
        }
    }

    private fun updateTopNavigation(destinationId: Int) {
        val utilityContainer = binding?.root?.findViewById<LinearLayout>(R.id.missa_utility_actions)
        val topScroll = binding?.root?.findViewById<android.widget.HorizontalScrollView>(R.id.tv_top_navigation)
        val selectedId = selectedTopNavigationId(destinationId)

        universeButtonByDestId.forEach { (destId, button) ->
            val selected = destId == selectedId
            MissaUiFactory.stylePillSelection(button, selected)
            if (selected) {
                activeTopUniverseButton = button
                if (isLayout(TV or EMULATOR)) {
                    binding?.navHostFragment?.nextFocusUpId = button.id
                }
                button.post {
                    val scroll = binding?.root?.findViewById<android.widget.HorizontalScrollView>(R.id.tv_top_navigation)
                        ?: return@post
                    val targetX = (button.left + button.width / 2 - scroll.width / 2).coerceAtLeast(0)
                    scroll.smoothScrollTo(targetX, 0)
                }
            }
        }

        if (utilityContainer != null && isLayout(TV or EMULATOR)) {
            utilityContainer.children.filterIsInstance<MaterialButton>().forEach { utilBtn ->
                val destId = utilBtn.tag as? Int ?: return@forEach
                val selected = destId == selectedId
                MissaUiFactory.stylePillSelection(utilBtn, selected)
                if (selected) {
                    activeTopUniverseButton = utilBtn
                    binding?.navHostFragment?.nextFocusUpId = utilBtn.id
                }
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun isViewDescendantOf(child: View, ancestor: View): Boolean {
        var current: Any? = child
        while (current is View) {
            if (current === ancestor) return true
            current = current.parent
        }
        return false
    }

    private fun updateNavBar(destination: NavDestination) {
        this.hideKeyboard()

        if (destination.id == R.id.navigation_player) {
            // Ensure background radio/music stops cleanly when starting video playback
            DirectRadioPlayerManager.stop()
            DirectMusicPlayerManager.stop()
        }
        renderPersistentAudioMiniPlayer(
            radioState = DirectRadioPlayerManager.state.value,
            musicState = DirectMusicPlayerManager.state.value,
            currentDestId = destination.id
        )

        // Fucks up anime info layout since that has its own layout
        binding?.castMiniControllerHolder?.isVisible =
            !listOf(
                R.id.navigation_results_phone,
                R.id.navigation_results_tv,
                R.id.navigation_player
            ).contains(destination.id)

        // 4.9.5 : « Toutes les diffusions » de Sports garde la barre des univers.
        val isUniverseDestination = universeNavigationEntries.any { it.destinationId == destination.id } ||
            destination.id == R.id.navigation_sports_streams

        val isNavVisible = isUniverseDestination || listOf(
            R.id.navigation_search,
            R.id.navigation_library,
            R.id.navigation_downloads,
            R.id.navigation_settings,
            R.id.navigation_download_child,
            R.id.navigation_download_queue,
            R.id.navigation_subtitles,
            R.id.navigation_chrome_subtitles,
            R.id.navigation_settings_player,
            R.id.navigation_settings_updates,
            R.id.navigation_settings_ui,
            R.id.navigation_settings_account,
            R.id.navigation_settings_providers,
            R.id.navigation_settings_general,
            R.id.navigation_settings_extensions,
            R.id.navigation_settings_plugins,
            R.id.navigation_test_providers,
        ).contains(destination.id)

        val isTvMode = isLayout(TV or EMULATOR)

        binding?.apply {
            navRailView.isVisible = false
            if (isTvMode) {
                // Android TV: horizontal top bar for universes + compact right-side utilities
                navView.isVisible = false
                missaTopShell.isVisible = isNavVisible
                tvTopNavigation.isVisible = isNavVisible
            } else if (useSideRail()) {
                // 4.9.5 : téléphone à l'horizontale (peu de hauteur) ou grande tablette : le menu
                // principal passe en colonne à gauche et le logo est masqué, pour laisser la
                // hauteur au contenu (avant : barre du bas + logo + univers = presque tout l'écran).
                navView.isVisible = false
                navRailView.isVisible = isNavVisible
                missaTopShell.isVisible = isUniverseDestination
                tvTopNavigation.isVisible = isUniverseDestination
                missaMobileBrandRow.isVisible = false
                if (isUniverseDestination) {
                    navRailView.menu.findItem(R.id.navigation_home)?.isChecked = true
                }
            } else {
                // Mobile: native bottom bar for main sections + top universe strip on universe pages
                navView.isVisible = isNavVisible
                if (!mobileBrandCollapsed) missaMobileBrandRow.isVisible = true
                missaTopShell.isVisible = isUniverseDestination
                tvTopNavigation.isVisible = isUniverseDestination
                if (isUniverseDestination) {
                    navView.menu.findItem(R.id.navigation_home)?.isChecked = true
                }
            }
            // Contenu, barre des univers et mini-lecteur décalés de la largeur de la colonne.
            val railOffset = if (navRailView.isVisible) resources.getDimensionPixelSize(R.dimen.nav_rail_view_width) else 0
            for (v in listOf(missaTopShell, missaRadioMiniPlayer, castMiniControllerHolder)) {
                (v.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                    if (lp.marginStart != railOffset) {
                        lp.marginStart = railOffset
                        v.layoutParams = lp
                    }
                }
            }
            navHostFragment.apply {
                layoutParams =
                    (navHostFragment.layoutParams as ViewGroup.MarginLayoutParams).apply {
                        marginStart = railOffset
                        marginEnd = 0
                    }
            }
            updateTopNavigation(destination.id)
        }
    }

    //private var mCastSession: CastSession? = null
    var mSessionManager: SessionManager? = null
    private val mSessionManagerListener: SessionManagerListener<Session> by lazy { SessionManagerListenerImpl() }

    private inner class SessionManagerListenerImpl : SessionManagerListener<Session> {
        override fun onSessionStarting(session: Session) {
        }

        override fun onSessionStarted(session: Session, sessionId: String) {
            invalidateOptionsMenu()
        }

        override fun onSessionStartFailed(session: Session, i: Int) {
        }

        override fun onSessionEnding(session: Session) {
        }

        override fun onSessionResumed(session: Session, wasSuspended: Boolean) {
            invalidateOptionsMenu()
        }

        override fun onSessionResumeFailed(session: Session, i: Int) {
        }

        override fun onSessionSuspended(session: Session, i: Int) {
        }

        override fun onSessionEnded(session: Session, error: Int) {
        }

        override fun onSessionResuming(session: Session, s: String) {
        }
    }

    /**
     * NAV-AUDIT : quand une fenêtre (dialogue, feuille du bas, onboarding) s'ouvre par-dessus,
     * la sélection part dans cette fenêtre. Le cadre vert de l'écran principal restait figé
     * derrière : on le cache, et on pose un cadre dans la fenêtre ouverte. Il revient sur
     * l'élément sélectionné à la fermeture.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!isLayout(TV or EMULATOR)) return
        val outline = TvFocus.focusOutline.get() ?: return
        if (hasFocus) {
            TvFocus.updateFocusView(currentFocus ?: TvFocus.lastFocus.get(), same = true)
        } else {
            outline.isVisible = false
            val decor = window.decorView
            // La fenêtre du dialogue reçoit le focus juste après : on la cherche au tour suivant.
            decor.postDelayed({ MissaWindowFocusRing.attachToFocusedWindows(decor) }, 80)
        }
    }

    override fun onResume() {
        super.onResume()
        // AUDIT H3: the application language can change while the Activity is alive (setup
        // language screen, settings). The strip was built once in onCreate and kept the old
        // language, so rebuild it when the preference moved.
        if (currentLocalePreferenceTag() != stripLocaleTag) {
            val navHost =
                supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
            if (navHost != null) setupTopNavigation(navHost.navController)
        }
        afterPluginsLoadedEvent += ::onAllPluginsLoaded
        setActivityInstance(this)
        MissaLicenceGate.onResume(this)
        try {
            if (isCastApiAvailable()) {
                mSessionManager?.addSessionManagerListener(mSessionManagerListener)
            }
        } catch (e: Exception) {
            logError(e)
        }
    }

    override fun onPause() {
        super.onPause()
        MissaLicenceGate.onPause()

        // Start any delayed updates
        if (ApkInstaller.delayedInstaller?.startInstallation() == true) {
            Toast.makeText(this, R.string.update_started, Toast.LENGTH_LONG).show()
        }
        try {
            if (isCastApiAvailable()) {
                mSessionManager?.removeSessionManagerListener(mSessionManagerListener)
                //mCastSession = null
            }
        } catch (e: Exception) {
            logError(e)
        }
    }

    /** Mini-lecteur radio : logo principal, puis logos de secours, puis icône radio. */
    private fun loadMiniRadioLogo(view: ImageView, stationId: String, logos: List<String>, index: Int) {
        if (index == 0) {
            if (view.getTag(R.id.missa_radio_logo_key) == stationId) return // déjà affiché
            view.setTag(R.id.missa_radio_logo_key, stationId)
        } else if (view.getTag(R.id.missa_radio_logo_key) != stationId) {
            return // une autre station a pris la place pendant le chargement
        }
        val url = logos.getOrNull(index)
        if (url == null) {
            view.setImageResource(R.drawable.ic_missa_radio)
            return
        }
        view.loadImage(url) {
            listener(onError = { _, _ -> view.post { loadMiniRadioLogo(view, stationId, logos, index + 1) } })
        }
    }

    /** NAV-PERF : instant (uptimeMillis) du dernier déplacement par flèche réellement traité. */
    private var lastHandledDpadMoveTime = 0L

    private fun isDpadMoveKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT

    /**
     * NAV-PERF : appui long sur une flèche (voir MissaTvFocusHelper.shouldDropDpadRepeat).
     * Pas dans le lecteur vidéo, où gauche/droite maintenus font avancer la lecture, ni dans
     * un champ de saisie, où ils déplacent le curseur du texte.
     * Renvoie vrai si l'événement doit être ignoré.
     */
    private fun throttleDpadRepeat(event: KeyEvent): Boolean {
        if (!isDpadMoveKey(event.keyCode)) return false
        if (event.action == KeyEvent.ACTION_UP) {
            MissaTvFocusHelper.isFastNavigating = false
            return false
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (currentFocus is android.widget.EditText) return false
        val destId = (supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment)
            ?.navController?.currentDestination?.id
        if (destId == R.id.navigation_player) return false

        MissaTvFocusHelper.isFastNavigating = event.repeatCount > 0
        if (MissaTvFocusHelper.shouldDropDpadRepeat(
                repeatCount = event.repeatCount,
                eventTime = event.eventTime,
                now = SystemClock.uptimeMillis(),
                lastHandledMoveTime = lastHandledDpadMoveTime
            )
        ) {
            return true
        }
        lastHandledDpadMoveTime = event.eventTime
        return false
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Une répétition écartée est consommée : ni le focus ni les écouteurs ne la voient.
        if (isLayout(TV or EMULATOR) && throttleDpadRepeat(event)) return true
        if (event.action == KeyEvent.ACTION_DOWN && isLayout(TV or EMULATOR)) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_BUTTON_A -> {
                    if (event.repeatCount == 0) {
                        recoverLostTvFocus()
                        armClickFocusGuard(currentFocus)
                    }
                }

                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    // L'utilisateur reprend la main : on repart de la pastille cliquée si le
                    // focus s'est perdu, puis on arrête de « garder » le focus.
                    recoverLostTvFocus()
                    clearClickFocusGuard()
                }
            }
        }
        return CommonActivity.dispatchKeyEvent(this, event) ?: super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOICE_ASSIST || keyCode == KeyEvent.KEYCODE_SEARCH) {
            val navHost = supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
            val currentFragment = navHost?.childFragmentManager?.primaryNavigationFragment
            if (currentFragment is MediaUniverseFragment && currentFragment.triggerVoiceOrTextSearch()) {
                return true
            }
            // 4.9.5 (audit TV) : ailleurs, la touche Recherche ne faisait rien. Elle ouvre
            // maintenant l'écran de recherche.
            val navController = navHost?.navController
            if (navController != null && navController.currentDestination?.id != R.id.navigation_search &&
                navController.currentDestination?.id != R.id.navigation_player
            ) {
                val opened = runCatching { navigateTopLevelDestination(navController, R.id.navigation_search) }.isSuccess
                if (opened) return true
            }
        }
        return CommonActivity.onKeyDown(this, keyCode, event) ?: super.onKeyDown(keyCode, event)
    }


    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        onUserLeaveHint(this)
    }

    @SuppressLint("ApplySharedPref") // commit since the op needs to be synchronous
    private fun showConfirmExitDialog(settingsManager: SharedPreferences) {
        val confirmBeforeExit = settingsManager.getInt(getString(R.string.confirm_exit_key), -1)

        if (confirmBeforeExit == 1 || (confirmBeforeExit == -1 && isLayout(PHONE))) {
            // finish() causes a bug on some TVs where player
            // may keep playing after closing the app.
            if (isLayout(TV)) exitProcess(0) else finish()
            return
        }

        val dialogView = layoutInflater.inflate(R.layout.confirm_exit_dialog, null)
        val dontShowAgainCheck: CheckBox = dialogView.findViewById(R.id.checkboxDontShowAgain)
        val builder: AlertDialog.Builder = AlertDialog.Builder(this)
        builder.setView(dialogView)
            .setTitle(R.string.confirm_exit_dialog)
            .setNegativeButton(R.string.no) { _, _ -> /*NO-OP*/ }
            .setPositiveButton(R.string.yes) { _, _ ->
                if (dontShowAgainCheck.isChecked) {
                    settingsManager.edit(commit = true) {
                        putInt(getString(R.string.confirm_exit_key), 1)
                    }
                }
                // finish() causes a bug on some TVs where player
                // may keep playing after closing the app.
                if (isLayout(TV)) exitProcess(0) else finish()
            }

        builder.show().setDefaultFocus()
    }

    override fun onDestroy() {
        filesToDelete.forEach { path ->
            val result = File(path).deleteRecursively()
            if (result) {
                Log.d(TAG, "Deleted temporary file: $path")
            } else {
                Log.d(TAG, "Failed to delete temporary file: $path")
            }
        }
        filesToDelete = setOf()
        val broadcastIntent = Intent()
        broadcastIntent.action = "restart_service"
        broadcastIntent.setClass(this, VideoDownloadRestartReceiver::class.java)
        this.sendBroadcast(broadcastIntent)
        afterPluginsLoadedEvent -= ::onAllPluginsLoaded
        detachBackPressedCallback("MainActivityDefault")
        DirectRadioPlayerManager.release()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        handleAppIntent(intent)
        super.onNewIntent(intent)
    }

    private fun handleAppIntent(intent: Intent?) {
        if (intent == null) return
        val str = intent.dataString
        loadCache()

        handleAppIntentUrl(this, str, false, intent.extras)
    }

    private fun NavDestination.matchDestination(@IdRes destId: Int): Boolean =
        hierarchy.any { it.id == destId }

    private var lastNavTime = 0L
    private fun onNavDestinationSelected(item: MenuItem, navController: NavController): Boolean {
        val currentTime = System.currentTimeMillis()
        // safeDebounce: Check if a previous tap happened within the last 400ms
        if (currentTime - lastNavTime < 400) return false
        lastNavTime = currentTime

        val destinationId = item.itemId

        // Check if we are already at the selected destination
        if (navController.currentDestination?.id == destinationId) return false

        // Parental PIN guard when leaving Kids universe via bottom bar (TRUST-01)
        if (navController.currentDestination?.id == R.id.navigation_universe_kids &&
            destinationId != R.id.navigation_universe_kids &&
            MissaUiFactory.isKidsModeLocked()
        ) {
            MissaUniverseDialogs.showKidsPinDialog(this, unlockOnly = true) { unlocked ->
                if (unlocked) {
                    performTopLevelNavigation(navController, destinationId)
                }
            }
            return false
        }

        // Make all nav buttons focus on this specific view when nextFocusRightId
        val targetView = when (destinationId) {
            // Please note that if R.id.navigation_home is readded, then it will only take affect when
            // navigation to home for the second time as onNavDestinationSelected will not get called
            // when first loading up the app

            // R.id.navigation_home -> R.id.home_preview_change_api
            R.id.navigation_search -> R.id.main_search
            R.id.navigation_library -> R.id.main_search
            R.id.navigation_downloads -> R.id.download_appbar
            else -> null
        }
        if (targetView != null && isLayout(TV or EMULATOR)) {
            // Horizontal TV navigation enters the selected screen with DPAD-down;
            // the legacy rail (when used) enters it with DPAD-right.
            val useTopNavigation = isLayout(TV or EMULATOR)
            val fromView = if (useTopNavigation) binding?.navView else binding?.navRailView
            if (fromView != null) {
                if (useTopNavigation) {
                    fromView.nextFocusDownId = targetView
                } else {
                    fromView.nextFocusRightId = targetView
                }

                for (focusView in arrayOf(
                    R.id.navigation_downloads,
                    R.id.navigation_home,
                    R.id.navigation_search,
                    R.id.navigation_library,
                    R.id.navigation_settings,
                )) {
                    val menuItemView = fromView.findViewById<View?>(focusView)
                    if (useTopNavigation) {
                        menuItemView?.nextFocusDownId = targetView
                    } else {
                        menuItemView?.nextFocusRightId = targetView
                    }
                }
            }
        }

        val isHomeReset = destinationId == R.id.navigation_home
        val builder = NavOptions.Builder().setLaunchSingleTop(true).setRestoreState(!isHomeReset)
            .setEnterAnim(R.anim.enter_anim)
            .setExitAnim(R.anim.exit_anim)
            .setPopEnterAnim(R.anim.pop_enter)
            .setPopExitAnim(R.anim.pop_exit)
        if (item.order and Menu.CATEGORY_SECONDARY == 0) {
            builder.setPopUpTo(
                navController.graph.findStartDestination().id,
                inclusive = false,
                saveState = !isHomeReset
            )
        }
        return try {
            navController.navigate(destinationId, null, builder.build())
            navController.currentDestination?.matchDestination(destinationId) == true
        } catch (e: IllegalArgumentException) {
            Log.e("NavigationError", "Failed to navigate: ${e.message}")
            false
        }
    }

    private val pluginsLock = Mutex()
    private fun onAllPluginsLoaded(success: Boolean = false) {
        ioSafe {
            pluginsLock.withLock {
                allProviders.withLock {
                    // Load cloned sites after plugins have been loaded since clones depend on plugins.
                    try {
                        getKey<Array<SettingsGeneral.CustomSite>>(USER_PROVIDER_API)?.let { list ->
                            list.forEach { custom ->
                                allProviders.firstOrNull {
                                    it::class.simpleName == custom.parentClassName
                                }?.let {
                                    allProviders.add(
                                        it::class.createInstance().apply {
                                            name = custom.name
                                            lang = custom.lang
                                            mainUrl = custom.url.trimEnd('/')
                                            canBeOverridden = false
                                        }
                                    )
                                }
                            }
                        }
                        // it.hashCode() is not enough to make sure they are distinct
                        apis = allProviders.distinctBy {
                            it.lang + it.name + it.mainUrl + it::class.qualifiedName
                        }
                        APIHolder.apiMap = null
                    } catch (e: Exception) {
                        logError(e)
                    }
                }
            }
        }
    }

    lateinit var viewModel: ResultViewModel2
    lateinit var syncViewModel: SyncViewModel
    private var libraryViewModel: LibraryViewModel? = null

    /** kinda dirty, however it signals that we should use the watch status as sync or not*/
    var isLocalList: Boolean = false
    override fun onCreateView(name: String, context: Context, attrs: AttributeSet): View? {

        viewModel = ViewModelProvider(this)[ResultViewModel2::class.java]
        syncViewModel = ViewModelProvider(this)[SyncViewModel::class.java]

        return super.onCreateView(name, context, attrs)
    }

    private fun hidePreviewPopupDialog() {
        bottomPreviewPopup.dismissSafe(this)
        lastPopupJob?.cancel()
        lastPopupJob = null
        bottomPreviewPopup = null
        bottomPreviewBinding = null
    }

    private var bottomPreviewPopup: Dialog? = null
    private var bottomPreviewBinding: BottomResultviewPreviewBinding? = null
    private fun showPreviewPopupDialog(): BottomResultviewPreviewBinding {
        val ret = (bottomPreviewBinding ?: run {

            val builder: Dialog
            val layout: Int

            if (isLayout(PHONE)) {
                builder =
                    BottomSheetDialog(this)
                layout = R.layout.bottom_resultview_preview
            } else {
                builder =
                    Dialog(this, R.style.DialogHalfFullscreen)
                layout = R.layout.bottom_resultview_preview_tv
                // No way to do this in styles :(
                builder.window?.setGravity(Gravity.CENTER_VERTICAL or Gravity.END)
            }

            val root = layoutInflater.inflate(layout, null, false)
            val binding = BottomResultviewPreviewBinding.bind(root)

            bottomPreviewBinding = binding
            builder.setContentView(root)
            builder.setOnDismissListener {
                bottomPreviewPopup = null
                bottomPreviewBinding = null
                viewModel.clear()
            }
            builder.setCanceledOnTouchOutside(true)
            builder.show()
            bottomPreviewPopup = builder
            binding
        })

        return ret
    }

    var binding: ActivityMainBinding? = null

    object TvFocus {
        data class FocusTarget(
            val width: Int,
            val height: Int,
            val x: Float,
            val y: Float,
        ) {
            companion object {
                fun lerp(a: FocusTarget, b: FocusTarget, lerp: Float): FocusTarget {
                    val ilerp = 1 - lerp
                    return FocusTarget(
                        width = (a.width * ilerp + b.width * lerp).toInt(),
                        height = (a.height * ilerp + b.height * lerp).toInt(),
                        x = a.x * ilerp + b.x * lerp,
                        y = a.y * ilerp + b.y * lerp
                    )
                }
            }
        }

        var last: FocusTarget = FocusTarget(0, 0, 0.0f, 0.0f)
        var current: FocusTarget = FocusTarget(0, 0, 0.0f, 0.0f)

        var focusOutline: WeakReference<View> = WeakReference(null)
        var lastFocus: WeakReference<View> = WeakReference(null)
        /**
         * PERF : une seule vérification différée à la fois. Avant, chaque passe de layout de la
         * vue focalisée (ou de son rail) empilait un nouveau postDelayed : en défilant un rail on
         * en accumulait des dizaines, toutes exécutées sur le thread principal.
         */
        private val delayedLayoutRefresh = Runnable {
            updateFocusView(lastFocus.get(), same = false)
        }
        private val delayedPostCheck = Runnable {
            updateFocusView(lastFocus.get(), same = true)
        }

        private val layoutListener: View.OnLayoutChangeListener =
            View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                // shitty fix for layouts
                lastFocus.get()?.apply {
                    updateFocusView(
                        this, same = true
                    )
                    val outline = focusOutline.get() ?: return@apply
                    outline.removeCallbacks(delayedLayoutRefresh)
                    outline.postDelayed(delayedLayoutRefresh, 300)
                }
            }
        private val attachListener: View.OnAttachStateChangeListener =
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    updateFocusView(v)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    // removes the focus view but not the listener as updateFocusView(null) will remove the listener
                    focusOutline.get()?.isVisible = false
                }
            }
        /*private val scrollListener = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                current = current.copy(x = current.x + dx, y = current.y + dy)
                setTargetPosition(current)
            }
        }*/

        private fun setTargetPosition(target: FocusTarget) {
            focusOutline.get()?.apply {
                layoutParams = layoutParams?.apply {
                    width = target.width
                    height = target.height
                }

                translationX = target.x
                translationY = target.y
                bringToFront()
            }
        }

        private var animator: ValueAnimator? = null

        private fun isInsideComposeView(view: View?): Boolean {
            var cur: Any? = view
            while (cur is View) {
                if (cur is androidx.compose.ui.platform.ComposeView ||
                    cur.javaClass.name.contains("ComposeView")
                ) {
                    return true
                }
                cur = cur.parent
            }
            return false
        }

        private fun isNonLeafFocusContainer(view: View): Boolean {
            if (view is RecyclerView ||
                view is ViewPager2 ||
                view is android.widget.AdapterView<*> ||
                view is androidx.fragment.app.FragmentContainerView ||
                view is android.widget.ScrollView ||
                view is android.widget.HorizontalScrollView ||
                view is androidx.core.widget.NestedScrollView ||
                view is androidx.swiperefreshlayout.widget.SwipeRefreshLayout ||
                view is com.google.android.material.tabs.TabLayout ||
                view is android.webkit.WebView ||
                view is androidx.coordinatorlayout.widget.CoordinatorLayout ||
                view is com.google.android.material.appbar.AppBarLayout ||
                view is androidx.appcompat.widget.Toolbar ||
                view is androidx.appcompat.widget.SearchView ||
                view is NavigationRailView ||
                view is BottomNavigationView
            ) {
                return true
            }
            if (view is ViewGroup) {
                val root = view.rootView
                val rw = root?.width ?: 0
                val rh = root?.height ?: 0
                if (rw > 0 && rh > 0 && view.measuredWidth > rw * 0.85f && view.measuredHeight > rh * 0.5f) {
                    return true
                }
            }
            return false
        }

        private val focusOnlyCache = java.util.WeakHashMap<android.graphics.drawable.Drawable.ConstantState, Boolean>()

        /**
         * Vrai pour un sélecteur qui ne dessine rien hors focus (outline_drawable et ses variantes) :
         * c'est un ancien contour de focus, que le cadre vert remplace. Un fond à états qui a un
         * aspect normal (pastille, bouton du lecteur…) n'est pas concerné.
         */
        private fun isFocusOnlyOutline(drawable: android.graphics.drawable.Drawable?): Boolean {
            if (drawable !is android.graphics.drawable.StateListDrawable) return false
            val state = drawable.constantState ?: return false
            focusOnlyCache[state]?.let { return it }
            val copy = state.newDrawable()?.mutate() as? android.graphics.drawable.StateListDrawable
            val result = copy != null && run {
                copy.state = IntArray(0)
                copy.current == null
            }
            focusOnlyCache[state] = result
            return result
        }

        /** PERF : le style (couleur/épaisseur/rayon) ne change que si la cible change. */
        private var lastStyledTarget: WeakReference<View> = WeakReference(null)

        private fun applyDynamicFocusOutlineStyle(focusOutline: View, targetView: View) {
            if (lastStyledTarget.get() === targetView && focusOutline.background != null) return
            lastStyledTarget = WeakReference(targetView)
            if (focusOutline is ImageView && focusOutline.drawable != null) {
                focusOutline.setImageDrawable(null)
            }
            val ctx = targetView.context
            val strokePx = ctx.resources.getDimensionPixelSize(R.dimen.missa_focus_stroke_width)
            // The navigation cursor is green; the brand accent stays on buttons/chips.
            val strokeColor = ctx.colorFromAttribute(R.attr.missaAccentNavigation)
            val radiusPx = when {
                targetView is MaterialButton -> targetView.cornerRadius.toFloat()
                targetView is CardView -> targetView.radius
                targetView.id == R.id.universe_card_root ->
                    ctx.resources.getDimension(R.dimen.missa_card_radius)
                else -> ctx.resources.getDimension(R.dimen.rounded_image_radius)
            }
            val shape = (focusOutline.background as? android.graphics.drawable.GradientDrawable)
                ?: android.graphics.drawable.GradientDrawable().also {
                    it.shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    it.setColor(android.graphics.Color.TRANSPARENT)
                    focusOutline.background = it
                }
            shape.cornerRadius = radiusPx
            shape.setStroke(strokePx, strokeColor)
        }

        @MainThread
        fun updateFocusView(newFocus: View?, same: Boolean = false) {
            val focusOutline = focusOutline.get() ?: return
            val lastView = lastFocus.get()
            val exactlyTheSame = lastView == newFocus && newFocus != null
            if (!exactlyTheSame) {
                lastView?.removeOnLayoutChangeListener(layoutListener)
                lastView?.removeOnAttachStateChangeListener(attachListener)
                (lastView?.parent as? RecyclerView)?.apply {
                    removeOnLayoutChangeListener(layoutListener)
                    //removeOnScrollListener(scrollListener)
                }
            }

            val wasGone = focusOutline.isGone

            val visible = newFocus != null &&
                newFocus.measuredHeight > 0 &&
                newFocus.measuredWidth > 0 &&
                newFocus.isShown &&
                newFocus.tag != "tv_no_focus_tag" &&
                !isInsideComposeView(newFocus) &&
                !isNonLeafFocusContainer(newFocus)
            focusOutline.isVisible = visible
            // 4.9.5 (audit TV) : le focus est parti sur un élément sans contour (champ de
            // recherche…). On oublie l'ancien élément : sinon le moindre défilement redessinait
            // le contour vert sur lui (« Accueil » encadré alors que le curseur est ailleurs).
            if (!visible && !same && !exactlyTheSame && newFocus != null) {
                lastFocus = WeakReference(null)
            }

            if (visible && newFocus != null) {
                // Prevent duplicate foreground/background focus rings (e.g. @drawable/outline_drawable) inside MainActivity.
                // NAV-AUDIT : on ne retire que les sélecteurs « contour de focus » (rien à l'état normal).
                // Avant, tout fond à états était effacé au premier passage du curseur : un bouton ou une
                // pastille perdait pour de bon son fond et sa couleur « sélectionné ».
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M &&
                    isFocusOnlyOutline(newFocus.foreground)
                ) {
                    newFocus.foreground = null
                }
                if (newFocus !is MaterialButton && isFocusOnlyOutline(newFocus.background)) {
                    newFocus.background = null
                }
                applyDynamicFocusOutlineStyle(focusOutline, newFocus)
            }

            if (!exactlyTheSame) {
                val animOk = (newFocus ?: lastView)?.context?.let { MissaUiFactory.areAnimationsEnabled(it) } ?: true
                val rootWidth = focusOutline.rootView.width.takeIf { it > 0 } ?: Int.MAX_VALUE
                val focusScale = if (visible && newFocus != null && newFocus.measuredWidth <= rootWidth * 0.7f) {
                    1.05f
                } else {
                    1.0f
                }
                if (animOk) {
                    lastView?.animate()?.scaleX(1.0f)?.scaleY(1.0f)?.setDuration(130)?.start()
                    if (visible && newFocus != null) {
                        newFocus.animate().scaleX(focusScale).scaleY(focusScale).setDuration(150).start()
                    }
                } else {
                    lastView?.apply { scaleX = 1.0f; scaleY = 1.0f }
                    if (visible && newFocus != null) {
                        newFocus.scaleX = focusScale
                        newFocus.scaleY = focusScale
                    }
                }
            }

            if (visible && newFocus != null) {
                lastFocus = WeakReference(newFocus)
                // Horizontal rails step strictly at viewport edges via LinearListLayout.requestChildRectangleOnScreen;
                // never auto-snap focused items back to column 0 so adjacent cell columns stay static across rows.
                val targetDx = 0

                val sx = newFocus.scaleX
                val sy = newFocus.scaleY
                val insetL = ((newFocus as? MaterialButton)?.insetLeft ?: 0) * sx
                val insetT = ((newFocus as? MaterialButton)?.insetTop ?: 0) * sy
                val insetR = ((newFocus as? MaterialButton)?.insetRight ?: 0) * sx
                val insetB = ((newFocus as? MaterialButton)?.insetBottom ?: 0) * sy
                val visualWidth = ((newFocus.measuredWidth * sx) - insetL - insetR).toInt().coerceAtLeast(1)
                val visualHeight = ((newFocus.measuredHeight * sy) - insetT - insetB).toInt().coerceAtLeast(1)

                val out = IntArray(2)
                newFocus.getLocationInWindow(out)
                val (screenX, screenY) = out
                var x = screenX.toFloat() + insetL
                val y = screenY.toFloat() + insetT
                val (currentX, currentY) = focusOutline.translationX to focusOutline.translationY

                if (!newFocus.isLtr()) {
                    x = x - focusOutline.rootView.width + visualWidth
                }
                x -= targetDx

                // out of bounds = 0,0
                if (screenX == 0 && screenY == 0) {
                    focusOutline.isVisible = false
                }
                if (!exactlyTheSame) {
                    (newFocus.parent as? RecyclerView)?.apply {
                        addOnLayoutChangeListener(layoutListener)
                        //addOnScrollListener(scrollListener)
                    }
                    newFocus.addOnLayoutChangeListener(layoutListener)
                    newFocus.addOnAttachStateChangeListener(attachListener)
                }
                val start = FocusTarget(
                    x = currentX,
                    y = currentY,
                    width = focusOutline.measuredWidth,
                    height = focusOutline.measuredHeight
                )
                val end = FocusTarget(
                    x = x,
                    y = y,
                    width = visualWidth,
                    height = visualHeight
                )

                // if they are the same within then snap, aka scrolling
                val deltaMinX = min(end.width / 2, 60.toPx)
                val deltaMinY = min(end.height / 2, 60.toPx)
                if (start.width == end.width && start.height == end.height && (start.x - end.x).absoluteValue < deltaMinX && (start.y - end.y).absoluteValue < deltaMinY) {
                    animator?.cancel()
                    last = start
                    current = end
                    setTargetPosition(end)
                    return
                }

                // if running then "reuse"
                if (animator?.isRunning == true) {
                    current = end
                    return
                } else {
                    animator?.cancel()
                }


                last = start
                current = end

                // if previously gone, then tp
                if (wasGone) {
                    setTargetPosition(current)
                    return
                }

                // animate between a and b
                animator = ValueAnimator.ofFloat(0.0f, 1.0f).apply {
                    startDelay = 0
                    duration = 200
                    addUpdateListener { animation ->
                        val animatedValue = animation.animatedValue as Float
                        val target = FocusTarget.lerp(last, current, minOf(animatedValue, 1.0f))
                        setTargetPosition(target)
                    }
                    start()
                }

                // post check
                if (!same) {
                    focusOutline.removeCallbacks(delayedPostCheck)
                    focusOutline.postDelayed(delayedPostCheck, 200)
                }

                /*

                the following is working, but somewhat bad code code

                if (!wasGone) {
                    (focusOutline.parent as? ViewGroup)?.let {
                        TransitionManager.endTransitions(it)
                        TransitionManager.beginDelayedTransition(
                            it,
                            TransitionSet().addTransition(ChangeBounds())
                                .addTransition(ChangeTransform())
                                .setDuration(100)
                        )
                    }
                }

                focusOutline.layoutParams = focusOutline.layoutParams?.apply {
                    width = newFocus.measuredWidth
                    height = newFocus.measuredHeight
                }
                focusOutline.translationX = x.toFloat()
                focusOutline.translationY = y.toFloat()*/
            }
        }
    }

    // ------------------------------------------------------------------ bloqueur de pop-up
    // Les extensions ne peuvent pas ouvrir d'elles-mêmes de pages web ni d'autres
    // applications (liens publicitaires) : voir MissaPopupBlocker.
    override fun startActivity(intent: Intent?) {
        if (com.lagradost.cloudstream3.utils.MissaPopupBlocker.blockIntent(intent)) return
        super.startActivity(intent)
    }

    override fun startActivity(intent: Intent?, options: Bundle?) {
        if (com.lagradost.cloudstream3.utils.MissaPopupBlocker.blockIntent(intent)) return
        super.startActivity(intent, options)
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        if (com.lagradost.cloudstream3.utils.MissaPopupBlocker.blockIntent(intent)) return
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        app.initClient(this, ignoreSSL = false)
        @OptIn(UnsafeSSL::class)
        insecureApp.initClient(this, ignoreSSL = true)

        val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)

        setLastError(this)
        // Plantage ou arrêt forcé par Android lors du dernier lancement : rapport anonyme
        // envoyé au serveur dès qu'il y a du réseau (page /admin/ du site).
        safe { com.lagradost.cloudstream3.ui.activation.MissaCrashReporter.collectAndSchedule(this, lastError) }

        val settingsForProvider = SettingsJson()
        settingsForProvider.enableAdult =
            settingsManager.getBoolean(getString(R.string.enable_nsfw_on_providers_key), false)

        MainAPI.settingsForProvider = settingsForProvider

        loadThemes(this)
        enableEdgeToEdgeCompat()
        setNavigationBarColorCompat(R.attr.primaryGrayBackground)
        updateLocale()
        super.onCreate(savedInstanceState)
        try {
            if (isCastApiAvailable()) {
                CastContext.getSharedInstance(this) { it.run() }
                    .addOnSuccessListener { mSessionManager = it.sessionManager }
            }
        } catch (t: Throwable) {
            logError(t)
        }

        // THEME-06: keep a 32-bit window surface. Some TV boxes still hand out an RGB_565
        // surface, which quantises the top-strip gradients into visible steps ("coupures").
        window.setFormat(PixelFormat.RGBA_8888)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        updateTv()

        // backup when we update the app, I don't trust myself to not boot lock users, might want to make this a setting?
        safe {
            val appVer = BuildConfig.VERSION_NAME
            val lastAppAutoBackup: String = getKey<String>("VERSION_NAME") ?: ""
            if (appVer != lastAppAutoBackup) {
                setKey("VERSION_NAME", BuildConfig.VERSION_NAME)
                if (lastAppAutoBackup.isEmpty()) return@safe

                safe {
                    backup(this)
                }
                safe {
                    // Recompile oat on new version
                    PluginManager.deleteAllOatFiles(this)
                }
            }
        }

        // just in case, MAIN SHOULD *NEVER* BOOT LOOP CRASH
        binding = try {
            if (isLayout(TV or EMULATOR)) {
                val newLocalBinding = ActivityMainTvBinding.inflate(layoutInflater, null, false)
                setContentView(newLocalBinding.root)

                if (isLayout(TV or EMULATOR) && ANIMATED_OUTLINE) {
                    TvFocus.focusOutline = WeakReference(newLocalBinding.focusOutline)
                    newLocalBinding.root.viewTreeObserver.addOnScrollChangedListener {
                        TvFocus.updateFocusView(TvFocus.lastFocus.get(), same = true)
                    }
                    newLocalBinding.root.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
                        TvFocus.updateFocusView(newFocus)
                    }
                    newLocalBinding.root.viewTreeObserver.addOnGlobalFocusChangeListener(clickFocusGuardListener)
                } else {
                    newLocalBinding.focusOutline.isVisible = false
                }

                if (isLayout(TV)) {
                    // Put here any button you don't want focusing it to center the view
                    val exceptionButtons = listOf(
                        //R.id.home_preview_play_btt,
                        R.id.home_preview_info_btt,
                        R.id.home_preview_hidden_next_focus,
                        R.id.home_preview_hidden_prev_focus,
                        R.id.hero_primary_cta,
                        R.id.hero_details_cta,
                        R.id.result_play_movie_button,
                        R.id.result_play_series_button,
                        R.id.result_resume_series_button,
                        R.id.result_play_trailer_button,
                        R.id.result_bookmark_Button,
                        R.id.result_favorite_Button,
                        R.id.result_subscribe_Button,
                        R.id.result_search_Button,
                        R.id.result_episodes_show_button,
                    )

                    newLocalBinding.root.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
                        if (exceptionButtons.contains(newFocus?.id)) return@addOnGlobalFocusChangeListener
                        var ancestor: View? = newFocus?.parent as? View
                        while (ancestor != null) {
                            if (ancestor is RecyclerView) {
                                val lm = ancestor.layoutManager
                                if (lm is com.lagradost.cloudstream3.ui.universe.MissaVerticalUniverseLayoutManager ||
                                    lm is com.lagradost.cloudstream3.ui.universe.MissaAlignedGridLayoutManager ||
                                    lm is LinearListLayout ||
                                    lm is com.lagradost.cloudstream3.ui.GrdLayoutManager
                                ) {
                                    return@addOnGlobalFocusChangeListener
                                }
                            }
                            if (ancestor.id == R.id.missa_radio_mini_player ||
                                ancestor.id == R.id.missa_top_shell
                            ) {
                                return@addOnGlobalFocusChangeListener
                            }
                            ancestor = ancestor.parent as? View
                        }
                        centerView(newFocus)
                    }
                }

                ActivityMainBinding.bind(newLocalBinding.root) // this may crash
            } else {
                val newLocalBinding = ActivityMainBinding.inflate(layoutInflater, null, false)
                setContentView(newLocalBinding.root)
                newLocalBinding
            }
        } catch (t: Throwable) {
            showToast(txt(R.string.unable_to_inflate, t.message ?: ""), Toast.LENGTH_LONG)
            null
        }

        binding?.apply {
            fixSystemBarsPadding(
                navView,
                heightResId = R.dimen.nav_view_height,
                padTop = isLayout(TV or EMULATOR),
                overlayCutout = false
            )

            fixSystemBarsPadding(
                navRailView,
                widthResId = R.dimen.nav_rail_view_width,
                padRight = false,
                padTop = false
            )

            fixSystemBarsPadding(
                missaTopShell,
                padTop = true,
                padBottom = false,
                overlayCutout = false
            )

            composeView.apply {
                setContent {
                    CloudStreamThemeAppSettings {
                        MainActivityScreen.Content()
                    }
                }
            }
        }

        // overscan
        val padding = settingsManager.getInt(getString(R.string.overscan_key), 0).toPx
        binding?.homeRoot?.setPadding(padding, padding, padding, padding)

        changeStatusBarState(isLayout(EMULATOR))

        /** Biometric stuff for users without accounts **/
        val noAccounts = settingsManager.getBoolean(
            getString(R.string.skip_startup_account_select_key),
            false
        ) || accounts.count() <= 1

        if (isLayout(PHONE) && isAuthEnabled(this) && noAccounts) {
            if (deviceHasPasswordPinLock(this)) {
                startBiometricAuthentication(this, R.string.biometric_authentication_title, false)

                promptInfo?.let { prompt ->
                    biometricPrompt?.authenticate(prompt)
                }

                // hide background while authenticating, Sorry moms & dads 🙏
                binding?.navHostFragment?.isInvisible = true
            }
        }

        // Automatically enable jsdelivr if cant connect to raw.githubusercontent.com
        if (this.getKey<Boolean>(getString(R.string.jsdelivr_proxy_key)) == null && isNetworkAvailable()) {
            main {
                if (checkGithubConnectivity()) {
                    this.setKey(getString(R.string.jsdelivr_proxy_key), false)
                } else {
                    this.setKey(getString(R.string.jsdelivr_proxy_key), true)
                    showSnackbar(
                        this@MainActivity,
                        R.string.jsdelivr_enabled,
                        Snackbar.LENGTH_LONG,
                        R.string.revert
                    ) { setKey(getString(R.string.jsdelivr_proxy_key), false) }
                }
            }
        }

        ioSafe { SafeFile.check(this@MainActivity) }

        // Univers TV en direct : à chaque démarrage, on récupère la liste tv/chaines.m3u du
        // dépôt GitHub (rien n'est téléchargé si elle n'a pas changé depuis la dernière fois).
        ioSafe { MissaLiveTv.refresh(this@MainActivity) }
        // Univers Jeux : catalogue game/catalogue.json, relu s'il a plus d'une heure (DATA-01 :
        // il était retéléchargé à chaque ouverture ; l'écran Jeux garde son bouton Actualiser).
        ioSafe { MissaGames.refreshCatalogue(this@MainActivity, force = false) }

        // Safe mode is a diagnostic aid, not a kill switch. It used to guard the whole
        // startup loading block, so a single crash - which writes filesDir/last_error and
        // is only cleared by setLastError() - left every extension installed but dead
        // until app data was wiped. Local plugins are always loaded now (their failures
        // are isolated inside loadPlugin), while the online repository sync stays
        // suppressed so the extension at fault cannot be refreshed back into a crash loop.
        val safeModeFilePresent = PluginManager.checkSafeModeFile()
        val crashedLastRun = lastError != null
        val safeModeActive = safeModeFilePresent || crashedLastRun

        if (safeModeFilePresent) {
            safe { showToast(R.string.safe_mode_file, Toast.LENGTH_LONG) }
        }

        // Premier lancement : écran de chargement bloquant jusqu'à 100 % (extensions installées
        // et chargées). Pas en mode sans échec : rien n'y serait installé.
        if (!safeModeActive) {
            safe { com.lagradost.cloudstream3.ui.universe.MissaStartupLoader.attachIfNeeded(this) }
        }
        // Signe de vie quotidien (appli encore installée ou non, page /admin/ du site).
        safe { com.lagradost.cloudstream3.ui.activation.MissaHeartbeatWorker.schedule(this) }

        ioSafe {
            DataStoreHelper.currentHomePage?.let { homeApi ->
                mainPluginsLoadedEvent.invoke(loadSinglePlugin(this@MainActivity, homeApi))
            } ?: run {
                mainPluginsLoadedEvent.invoke(false)
            }

            if (safeModeActive) {
                Log.i(
                    "MAINACT",
                    "Safe mode active (file=$safeModeFilePresent, crash=$crashedLastRun): " +
                        "skipping online plugin sync, still loading local plugins"
                )
            } else {
                ioSafe {
                  var startupOk = false
                  try {
                    // Extensions imposées par extensions/config.json du dépôt : dépôts,
                    // extensions et univers. Avant le chargement des extensions en ligne.
                    val configChanged = runCatching { MissaExtensionsConfig.sync(this@MainActivity) }
                        .onFailure { logError(it) }.getOrDefault(false)
                    com.lagradost.cloudstream3.ui.universe.MissaStartupLoader.onLoading()
                    val now = System.currentTimeMillis()
                    val lastCheck = getKey<Long>("missa_plugin_update_check_v1") ?: 0L
                    // DATA-01 : toutes les 6 h en Wi-Fi, une fois par jour sur données mobiles.
                    val updateEvery = if (com.lagradost.cloudstream3.ui.universe.MissaDataUsage.isMetered(this@MainActivity)) {
                        24L * 60L * 60L * 1000L
                    } else {
                        6L * 60L * 60L * 1000L
                    }
                    val checkDue = lastCheck <= 0L || now < lastCheck ||
                        now - lastCheck >= updateEvery
                    if (settingsManager.getBoolean(
                            getString(R.string.auto_update_plugins_key),
                            true
                        ) && checkDue
                    ) {
                        // Loading installed plugins is required at every launch; querying every
                        // repository and downloading their archives is not. An explicit update
                        // from the Extensions screen remains available at any time.
                        setKey("missa_plugin_update_check_v1", now)
                        PluginManager.___DO_NOT_CALL_FROM_A_PLUGIN_updateAllOnlinePluginsAndLoadThem(
                            this@MainActivity
                        )
                    } else {
                        ___DO_NOT_CALL_FROM_A_PLUGIN_loadAllOnlinePlugins(this@MainActivity)
                    }
                    // 4.9.8 : premier lancement (écran de chargement) ou configuration des
                    // extensions changée : copies des pages d'accueil préparées deux par deux,
                    // écrites sur l'appareil (pas gardées en mémoire), 2 min au plus.
                    if (com.lagradost.cloudstream3.ui.universe.MissaStartupLoader.isActive() || configChanged) {
                        runCatching {
                            com.lagradost.cloudstream3.ui.universe.MissaContentPrefetch.run(this@MainActivity) { done, total ->
                                com.lagradost.cloudstream3.ui.universe.MissaStartupLoader.onPrepareProgress(done, total)
                            }
                        }.onFailure { logError(it) }
                    }
                    startupOk = true
                  } finally {
                    // Toujours fermer l'écran de chargement, même après une erreur.
                    com.lagradost.cloudstream3.ui.universe.MissaStartupLoader.onFinished(startupOk)
                  }

                    //Automatically download not existing plugins, using mode specified.
                    /*val autoDownloadPlugin = AutoDownloadMode.getEnum(
                        settingsManager.getInt(
                            getString(R.string.auto_download_plugins_key),
                            0
                        )
                    ) ?: AutoDownloadMode.Disable
                    if (autoDownloadPlugin != AutoDownloadMode.Disable) {
                        PluginManager.___DO_NOT_CALL_FROM_A_PLUGIN_downloadNotExistingPluginsAndLoad(
                            this@MainActivity,
                            autoDownloadPlugin
                        )
                    }*/
                }
            }

            ioSafe {
                PluginManager.___DO_NOT_CALL_FROM_A_PLUGIN_loadAllLocalPlugins(
                    this@MainActivity,
                    false
                )
            }

// Add your channel creation here

        }

        if (safeModeActive) {
            val builder: AlertDialog.Builder = AlertDialog.Builder(this)
            builder.setTitle(R.string.safe_mode_title)
            builder.setMessage(R.string.safe_mode_description)
            builder.apply {
                setPositiveButton(R.string.safe_mode_crash_info) { _, _ ->
                    val tbBuilder: AlertDialog.Builder = AlertDialog.Builder(context)
                    tbBuilder.setTitle(R.string.safe_mode_title)
                    tbBuilder.setMessage(lastError)
                    tbBuilder.show()
                }

                // MISSA 4.9.8 : après un plantage, proposer d'écrire à l'équipe (par e-mail).
                setNeutralButton(R.string.missa_support_title) { _, _ ->
                    com.lagradost.cloudstream3.ui.activation.MissaSupport.show(this@MainActivity)
                }

                // Dismissing used to leave last_error and the "safe" file on disk, so the
                // prompt came back on every single launch with no way out from the UI.
                setNegativeButton(R.string.safe_mode_resume) { _, _ ->
                    runCatching {
                        File(filesDir, "last_error").delete()
                        File(PluginManager.CLOUD_STREAM_FOLDER_PATH, "safe").delete()
                    }.onFailure {
                        Log.e("MAINACT", "Failed to clear safe mode markers", it)
                    }
                    lastError = null
                    ioSafe {
                        PluginManager.___DO_NOT_CALL_FROM_A_PLUGIN_updateAllOnlinePluginsAndLoadThem(
                            this@MainActivity
                        )
                    }
                }
            }
            builder.show().setDefaultFocus()
        }


        fun setUserData(status: Resource<SyncAPI.AbstractSyncStatus>?) {
            if (isLocalList) return
            bottomPreviewBinding?.apply {
                when (status) {
                    is Resource.Success -> {
                        resultviewPreviewBookmark.isEnabled = true
                        resultviewPreviewBookmark.setText(status.value.status.stringRes)
                        resultviewPreviewBookmark.setIconResource(status.value.status.iconRes)
                    }

                    is Resource.Failure -> {
                        resultviewPreviewBookmark.isEnabled = false
                        resultviewPreviewBookmark.setIconResource(R.drawable.ic_baseline_bookmark_border_24)
                        resultviewPreviewBookmark.text = status.errorString
                    }

                    else -> {
                        resultviewPreviewBookmark.isEnabled = false
                        resultviewPreviewBookmark.showProgress()
                        //resultviewPreviewBookmark.setIconResource(R.drawable.ic_baseline_bookmark_border_24)
                        //resultviewPreviewBookmark.setText(R.string.loading)
                    }
                }
            }
        }

        fun setWatchStatus(state: WatchType?) {
            if (!isLocalList || state == null) return

            bottomPreviewBinding?.resultviewPreviewBookmark?.apply {
                setIconResource(state.iconRes)
                setText(state.stringRes)
            }
        }

        fun setSubscribeStatus(state: Boolean?) {
            bottomPreviewBinding?.resultviewPreviewSubscribe?.apply {
                if (state != null) {
                    val drawable = if (state) {
                        R.drawable.ic_baseline_notifications_active_24
                    } else {
                        R.drawable.baseline_notifications_none_24
                    }
                    setImageResource(drawable)
                }
                isVisible = state != null

                setOnClickListener {
                    viewModel.toggleSubscriptionStatus(context) { newStatus: Boolean? ->
                        if (newStatus == null) return@toggleSubscriptionStatus

                        val message = if (newStatus) {
                            // Kinda icky to have this here, but it works.
                            SubscriptionWorkManager.enqueuePeriodicWork(context)
                            R.string.subscription_new
                        } else {
                            R.string.subscription_deleted
                        }

                        val name = (viewModel.page.value as? Resource.Success)?.value?.title
                            ?: txt(R.string.no_data).asStringNull(context) ?: ""
                        showToast(txt(message, name), Toast.LENGTH_SHORT)
                    }
                }
            }
        }

        observe(viewModel.watchStatus, ::setWatchStatus)
        observe(syncViewModel.userData, ::setUserData)
        observeNullable(viewModel.subscribeStatus, ::setSubscribeStatus)

        observeNullable(viewModel.page) { resource ->
            if (resource == null) {
                hidePreviewPopupDialog()
                return@observeNullable
            }
            when (resource) {
                is Resource.Failure -> {
                    showToast(R.string.error)
                    viewModel.clear()
                    hidePreviewPopupDialog()
                }

                is Resource.Loading -> {
                    showPreviewPopupDialog().apply {
                        resultviewPreviewLoading.isVisible = true
                        resultviewPreviewResult.isVisible = false
                        resultviewPreviewLoadingShimmer.startShimmer()
                    }
                }

                is Resource.Success -> {
                    val d = resource.value
                    showPreviewPopupDialog().apply {
                        resultviewPreviewLoading.isVisible = false
                        resultviewPreviewResult.isVisible = true
                        resultviewPreviewLoadingShimmer.stopShimmer()

                        resultviewPreviewTitle.text = d.title

                        resultviewPreviewMetaType.setText(d.typeText)
                        resultviewPreviewMetaYear.setText(d.yearText)
                        resultviewPreviewMetaDuration.setText(d.durationText)
                        resultviewPreviewMetaRating.setText(d.ratingText)

                        resultviewPreviewDescription.setTextHtml(d.plotText)
                        if (isLayout(PHONE)) {
                            resultviewPreviewPoster.loadImage(
                                d.posterImage ?: d.posterBackgroundImage,
                                headers = d.posterHeaders
                            )
                        } else {
                            resultviewPreviewPoster.loadImage(
                                d.posterBackgroundImage ?: d.posterImage,
                                headers = d.posterHeaders
                            )
                        }

                        setUserData(syncViewModel.userData.value)
                        setWatchStatus(viewModel.watchStatus.value)
                        setSubscribeStatus(viewModel.subscribeStatus.value)

                        resultviewPreviewBookmark.setOnClickListener {
                            //viewModel.updateWatchStatus(WatchType.PLANTOWATCH)
                            if (isLocalList) {
                                val value = viewModel.watchStatus.value ?: WatchType.NONE

                                this@MainActivity.showBottomDialog(
                                    WatchType.entries.map { getString(it.stringRes) }.toList(),
                                    value.ordinal,
                                    this@MainActivity.getString(R.string.action_add_to_bookmarks),
                                    showApply = false,
                                    {}) {
                                    viewModel.updateWatchStatus(
                                        WatchType.entries[it],
                                        this@MainActivity
                                    )
                                }
                            } else {
                                val value =
                                    (syncViewModel.userData.value as? Resource.Success)?.value?.status
                                        ?: SyncWatchType.NONE

                                this@MainActivity.showBottomDialog(
                                    SyncWatchType.entries.map { getString(it.stringRes) }.toList(),
                                    value.ordinal,
                                    this@MainActivity.getString(R.string.action_add_to_bookmarks),
                                    showApply = false,
                                    {}) {
                                    syncViewModel.setStatus(SyncWatchType.entries[it].internalId)
                                    syncViewModel.publishUserData()
                                }
                            }
                        }

                        observeNullable(viewModel.favoriteStatus) observeFavoriteStatus@{ isFavorite ->
                            resultviewPreviewFavorite.isVisible = isFavorite != null
                            if (isFavorite == null) return@observeFavoriteStatus

                            val drawable = if (isFavorite) {
                                R.drawable.ic_baseline_favorite_24
                            } else {
                                R.drawable.ic_baseline_favorite_border_24
                            }

                            resultviewPreviewFavorite.setImageResource(drawable)
                        }

                        resultviewPreviewFavorite.setOnClickListener {
                            viewModel.toggleFavoriteStatus(this@MainActivity) { newStatus: Boolean? ->
                                if (newStatus == null) return@toggleFavoriteStatus

                                val message = if (newStatus) {
                                    R.string.favorite_added
                                } else {
                                    R.string.favorite_removed
                                }

                                val name = (viewModel.page.value as? Resource.Success)?.value?.title
                                    ?: txt(R.string.no_data).asStringNull(this@MainActivity) ?: ""
                                showToast(txt(message, name), Toast.LENGTH_SHORT)
                            }
                        }

                        if (isLayout(PHONE)) // dont want this clickable on tv layout
                            resultviewPreviewDescription.setOnClickListener { view ->
                                view.context?.let { ctx ->
                                    val builder: AlertDialog.Builder =
                                        AlertDialog.Builder(ctx, R.style.AlertDialogCustom)
                                    builder.setMessage(d.plotText.asString(ctx).html())
                                        .setTitle(d.plotHeaderText.asString(ctx))
                                        .show()
                                }
                            }

                        resultviewPreviewMoreInfo.setOnClickListener {
                            viewModel.clear()
                            hidePreviewPopupDialog()
                            lastPopup?.let {
                                loadSearchResult(it)
                            }
                        }
                    }
                }
            }
        }

//        ioSafe {
//            val plugins =
//                RepositoryParser.getRepoPlugins("https://raw.githubusercontent.com/recloudstream/TestPlugin/master/repo.json")
//                    ?: emptyList()
//            plugins.map {
//                println("Load plugin: ${it.name} ${it.url}")
//                RepositoryParser.loadSiteTemp(applicationContext, it.url, it.name)
//            }
//        }

        // init accounts
        ioSafe {
            // we need to run this after we init all apis, otherwise currentSyncApi will fuck itself
            this@MainActivity.runOnUiThread {
                // Change library icon with logo of current api in sync
                libraryViewModel =
                    ViewModelProvider(this@MainActivity)[LibraryViewModel::class.java]
                libraryViewModel?.currentApiName?.observe(this@MainActivity) {
                    val syncAPI = libraryViewModel?.currentSyncApi
                    Log.i("SYNC_API", "${syncAPI?.name}, ${syncAPI?.idPrefix}")
                    val icon = if (syncAPI?.idPrefix == localListApi.idPrefix) {
                        R.drawable.library_icon_selector
                    } else {
                        syncAPI?.icon ?: R.drawable.library_icon_selector
                    }

                    binding?.apply {
                        navRailView.menu.findItem(R.id.navigation_library)?.setIcon(icon)
                        navView.menu.findItem(R.id.navigation_library)?.setIcon(icon)
                    }
                }
            }
        }

        SearchResultBuilder.updateCache(this)

        ioSafe {
            initAll()
            // No duplicates (which can happen by registerMainAPI)
            apis = allProviders.distinctBy { it }
        }

        //  val navView: BottomNavigationView = findViewById(R.id.nav_view)
        setUpBackup()

        CommonActivity.init(this)
        val navHostFragment =
            supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        val navController = navHostFragment.navController
        setupTopNavigation(navController)
        setupPersistentRadioMiniPlayer(navController)

        navController.addOnDestinationChangedListener { _: NavController, navDestination: NavDestination, bundle: Bundle? ->
            // Intercept search and add a query
            updateNavBar(navDestination)
            safe {
                com.lagradost.cloudstream3.ui.activation.MissaCrashReporter.noteScreen(
                    this,
                    runCatching { resources.getResourceEntryName(navDestination.id) }.getOrNull()
                        ?: navDestination.label?.toString()
                )
            }
            if (navDestination.matchDestination(R.id.navigation_search) && !nextSearchQuery.isNullOrBlank()) {
                bundle?.apply {
                    this.putString(SearchFragment.SEARCH_QUERY, nextSearchQuery)
                }
            }

            if (navDestination.matchDestination(R.id.navigation_home)) {
                attachBackPressedCallback("MainActivity") {
                    showConfirmExitDialog(settingsManager)
                }
            } else detachBackPressedCallback("MainActivity")

            // 1st-Launch Musical Style Onboarding: once initial app setup is complete and the user
            // enters a primary universe screen, prompt them to select their music style(s) so
            // YouTube loads their newest official clips, singles, albums & playlists.
            val isPrimaryUniverseDest = universeNavigationEntries.any { it.destinationId == navDestination.id }
            if (isPrimaryUniverseDest &&
                getKey<Boolean>(HAS_DONE_SETUP_KEY, false) == true &&
                !DirectMusicPlayerManager.hasSelectedMusicStyles() &&
                !DirectMusicPlayerManager.hasPromptedOnboardingThisSession
            ) {
                binding?.root?.post {
                    if (!isFinishing &&
                        !isDestroyed &&
                        getKey<Boolean>(HAS_DONE_SETUP_KEY, false) == true &&
                        !DirectMusicPlayerManager.hasSelectedMusicStyles() &&
                        !DirectMusicPlayerManager.hasPromptedOnboardingThisSession
                    ) {
                        MissaUniverseDialogs.showMusicStyleOnboardingDialog(
                            context = this@MainActivity,
                            isInitialOnboarding = true
                        )
                    }
                }
            }
        }

        //val navController = findNavController(R.id.nav_host_fragment)

        /*navOptions = NavOptions.Builder()
            .setLaunchSingleTop(true)
            .setEnterAnim(R.anim.nav_enter_anim)
            .setExitAnim(R.anim.nav_exit_anim)
            .setPopEnterAnim(R.anim.nav_pop_enter)
            .setPopExitAnim(R.anim.nav_pop_exit)
            .setPopUpTo(navController.graph.startDestination, false)
            .build()*/

        val rippleColor = ColorStateList.valueOf(getResourceColor(R.attr.colorPrimary, 0.1f))

        binding?.navView?.apply {
            itemRippleColor = rippleColor
            itemActiveIndicatorColor = if (isLayout(TV or EMULATOR)) {
                ColorStateList.valueOf(getResourceColor(R.attr.colorPrimary, 1.0f))
            } else {
                rippleColor
            }
            setupWithNavController(navController)
            setOnItemSelectedListener { item ->
                onNavDestinationSelected(
                    item,
                    navController
                )
            }

        }

        binding?.navRailView?.apply {
            if (isLayout(PHONE)) {
                itemRippleColor = rippleColor
                itemActiveIndicatorColor = rippleColor
            } else {
                val rippleColor = ColorStateList.valueOf(getResourceColor(R.attr.textColor, 1.0f))
                val rippleColorTransparent =
                    ColorStateList.valueOf(getResourceColor(R.attr.textColor, 0.2f))
                itemSpacing = 12.toPx // expandedItemSpacing does not have an attr
                itemRippleColor = rippleColorTransparent
                itemActiveIndicatorColor = rippleColor
            }
            setupWithNavController(navController)
            /*if (isLayout(TV or EMULATOR)) {
                background?.alpha = 200
            } else {
                background?.alpha = 255
            }*/

            setOnItemSelectedListener { item ->
                onNavDestinationSelected(
                    item,
                    navController
                )
            }


            fun noFocus(view: View) {
                view.tag = view.context.getString(R.string.tv_no_focus_tag)
                (view as? ViewGroup)?.let {
                    for (child in it.children) {
                        noFocus(child)
                    }
                }
            }
            //noFocus(this)

            val navProfileRoot = findViewById<LinearLayout>(R.id.nav_footer_root)

            if (isLayout(TV or EMULATOR)) {
                val navProfilePic = findViewById<ImageView>(R.id.nav_footer_profile_pic)
                val navProfileCard = findViewById<CardView>(R.id.nav_footer_profile_card)

                navProfileCard?.setOnClickListener {
                    showAccountSelectLinear()
                }

                val homeViewModel =
                    ViewModelProvider(this@MainActivity)[HomeViewModel::class.java]

                observe(homeViewModel.currentAccount) { currentAccount ->
                    if (currentAccount != null) {
                        navProfilePic?.loadImage(
                            currentAccount.image
                        )
                        navProfileRoot.isVisible = true
                    } else {
                        navProfileRoot.isGone = true
                    }
                }
            } else {
                navProfileRoot.isGone = true
            }
        }

        val rail = binding?.navRailView
        if (rail != null) {
            binding?.navRailView?.labelVisibilityMode =
                NavigationRailView.LABEL_VISIBILITY_UNLABELED
            //val focus = mutableSetOf<Int>()

            var prevId: Int? = null
            var prevView: View? = null

            // The genius engineers at google did not actually 
            // write a nextFocus for the navrail
            rail.findViewById<View?>(R.id.navigation_settings)?.nextFocusDownId =
                R.id.nav_footer_profile_card
            for (id in arrayOf(
                R.id.navigation_home,
                R.id.navigation_search,
                R.id.navigation_library,
                R.id.navigation_downloads,
                R.id.navigation_settings
            )) {
                val view = rail.findViewById<View?>(id) ?: continue
                prevId?.let { view.nextFocusUpId = it }
                prevView?.nextFocusDownId = id

                prevView = view
                prevId = id
                // Uncomment for focus expand
                /*if (!isLayout(TV)) {
                    view.onFocusChangeListener = null
                } else {
                    view.onFocusChangeListener =
                        View.OnFocusChangeListener { v, hasFocus ->
                            if (hasFocus) {
                                focus += id
                                binding?.navRailView?.labelVisibilityMode =
                                    NavigationRailView.LABEL_VISIBILITY_LABELED
                                binding?.navRailView?.expand()
                            } else {
                                focus -= id
                                v.post {
                                    if (focus.isEmpty()) {
                                        binding?.navRailView?.labelVisibilityMode =
                                            NavigationRailView.LABEL_VISIBILITY_UNLABELED
                                        binding?.navRailView?.collapse()
                                    }
                                }
                            }
                        }
                }*/
            }
        }

        // Navigation button long click functionality to scroll to top
        for (view in listOf(binding?.navView, binding?.navRailView)) {
            view?.findViewById<View?>(R.id.navigation_home)?.setOnLongClickListener {
                val recycler = binding?.root?.findViewById<RecyclerView?>(R.id.universe_master_recycler)
                    ?: binding?.root?.findViewById<RecyclerView?>(R.id.home_master_recycler)
                recycler?.smoothScrollToPosition(0)
                return@setOnLongClickListener recycler != null
            }

            view?.findViewById<View?>(R.id.navigation_library)?.setOnLongClickListener {
                val viewPager = binding?.root?.findViewById<ViewPager2?>(R.id.viewpager)
                    ?: return@setOnLongClickListener false
                try {
                    val children = (viewPager[0] as? RecyclerView)?.children
                        ?: return@setOnLongClickListener false
                    for (child in children) {
                        child.findViewById<RecyclerView?>(R.id.page_recyclerview)
                            ?.smoothScrollToPosition(0)
                    }
                } catch (_: IndexOutOfBoundsException) {
                } catch (t: Throwable) {
                    logError(t)
                }
                return@setOnLongClickListener true
            }

            view?.findViewById<View?>(R.id.navigation_search)?.setOnLongClickListener {
                for (recyclerId in arrayOf(
                    R.id.search_master_recycler,
                    R.id.search_autofit_results,
                    R.id.search_history_recycler
                )) {
                    val recycler = binding?.root?.findViewById<RecyclerView?>(recyclerId)
                        ?: return@setOnLongClickListener false
                    recycler.smoothScrollToPosition(0)
                }
                return@setOnLongClickListener true
            }

            view?.findViewById<View?>(R.id.navigation_downloads)?.setOnLongClickListener {
                val recycler: RecyclerView? = binding?.root?.findViewById(R.id.download_list)
                    ?: binding?.root?.findViewById(R.id.download_child_list)
                recycler?.smoothScrollToPosition(0)
                return@setOnLongClickListener recycler != null
            }
        }

        loadCache()
        updateHasTrailers()
        /*nav_view.setOnNavigationItemSelectedListener { item ->
            when (item.itemId) {
                R.id.navigation_home -> {
                    navController.navigate(R.id.navigation_home, null, navOptions)
                }
                R.id.navigation_search -> {
                    navController.navigate(R.id.navigation_search, null, navOptions)
                }
                R.id.navigation_downloads -> {
                    navController.navigate(R.id.navigation_downloads, null, navOptions)
                }
                R.id.navigation_settings -> {
                    navController.navigate(R.id.navigation_settings, null, navOptions)
                }
            }
            true
        }*/


        if (!checkWrite()) {
            requestRW()
            if (checkWrite()) return
        }
        //CastButtonFactory.setUpMediaRouteButton(this, media_route_button)

        // THIS IS CURRENTLY REMOVED BECAUSE HIGHER VERS OF ANDROID NEEDS A NOTIFICATION
        //if (!VideoDownloadManager.isMyServiceRunning(this, VideoDownloadKeepAliveService::class.java)) {
        //    val mYourService = VideoDownloadKeepAliveService()
        //    val mServiceIntent = Intent(this, mYourService::class.java).putExtra(START_VALUE_KEY, RESTART_ALL_DOWNLOADS_AND_QUEUE)
        //    this.startService(mServiceIntent)
        //}
//settingsManager.getBoolean("disable_automatic_data_downloads", true) &&

        // TODO RETURN TO TRUE
        /*
        if (isUsingMobileData()) {
            Toast.makeText(this, "Downloads not resumed on mobile data", Toast.LENGTH_LONG).show()
        } else {
            val keys = getKeys(VideoDownloadManager.KEY_RESUME_PACKAGES)
            val resumePkg = keys.mapNotNull { k -> getKey<VideoDownloadManager.DownloadResumePackage>(k) }

            // To remove a bug where this is permanent
            removeKeys(VideoDownloadManager.KEY_RESUME_PACKAGES)

            for (pkg in resumePkg) { // ADD ALL CURRENT DOWNLOADS
                VideoDownloadManager.downloadFromResume(this, pkg, false)
            }

            // ADD QUEUE
            // array needed because List gets cast exception to linkedList for some unknown reason
            val resumeQueue =
                getKey<Array<VideoDownloadManager.DownloadQueueResumePackage>>(VideoDownloadManager.KEY_RESUME_QUEUE_PACKAGES)

            resumeQueue?.sortedBy { it.index }?.forEach {
                VideoDownloadManager.downloadFromResume(this, it.pkg)
            }
        }*/


        /*
        val castContext = CastContext.getSharedInstance(applicationContext)
         fun buildMediaQueueItem(video: String): MediaQueueItem {
           // val movieMetadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_PHOTO)
            //movieMetadata.putString(MediaMetadata.KEY_TITLE, "CloudStream")
            val mediaInfo = MediaInfo.Builder(video.toUri().toString())
                .setStreamType(MediaInfo.STREAM_TYPE_NONE)
                .setContentType(MimeTypes.IMAGE_JPEG)
               // .setMetadata(movieMetadata).build()
                .build()
            return MediaQueueItem.Builder(mediaInfo).build()
        }*/
        if (BuildConfig.DEBUG) {
            var providersAndroidManifestString = "Current androidmanifest should be:\n"
            allProviders.withLock {
                for (api in allProviders) {
                    providersAndroidManifestString += "<data android:scheme=\"https\" android:host=\"${
                        api.mainUrl.removePrefix(
                            "https://"
                        )
                    }\" android:pathPrefix=\"/\"/>\n"
                }
            }
            println(providersAndroidManifestString)
        }

        handleAppIntent(intent)

        FcastManager().init(this, false)

        APIRepository.dubStatusActive = getApiDubstatusSettings()

        try {
            // this ensures that no unnecessary space is taken
            loadCache()
            File(filesDir, "exoplayer").deleteRecursively() // old cache
            deleteFileOnExit(File(cacheDir, "exoplayer"))   // current cache
        } catch (e: Exception) {
            logError(e)
        }
        println("Loaded everything")

        ioSafe {
            migrateResumeWatching()
            // Appareil léger : le moteur YouTube (lourd en mémoire) ne démarre qu'à la
            // première recherche musicale, pas à l'ouverture de l'application.
            if (!MissaDeviceProfile.isLowRam(this@MainActivity)) {
                MissaMusicProviders.warmUpYouTubeEngine()
            }
        }

        // 4.9.5 : chaîne de la page d'accueil Android TV seulement sur téléviseur et box, et
        // hors du fil d'affichage (requête au fournisseur de chaînes TV au démarrage).
        if (packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)) ioSafe {
            val channelId =
                TvChannelUtils.getChannelId(this@MainActivity, getString(R.string.app_name))
            if (channelId == null) {
                Log.d("TvChannel", "Channel not found, creating")
                TvChannelUtils.createTvChannel(this@MainActivity)
            } else {
                Log.d("TvChannel", "Channel ID: $channelId")
            }
        }

        getKey<String>(USER_SELECTED_HOMEPAGE_API)?.let { homepage ->
            DataStoreHelper.currentHomePage = homepage
            removeKey(USER_SELECTED_HOMEPAGE_API)
        }

        try {
            if (getKey<Boolean>(HAS_DONE_SETUP_KEY, false) != true) {
                navController.navigate(R.id.navigation_setup_language)
            }
        } catch (e: Exception) {
            logError(e)
        }

        attachBackPressedCallback("MainActivityDefault") {
            setNavigationBarColorCompat(R.attr.primaryGrayBackground)
            updateLocale()
            // On TV, pressing Back from content moves focus up to the active top bar universe pill first;
            // pressing Back again while focus is in the top bar exits normally (NAV-02).
            if (isLayout(TV or EMULATOR)) {
                val navHost = supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
                val currentDestId = navHost?.navController?.currentDestination?.id
                val isPrimaryUniverse = universeNavigationEntries.any { it.destinationId == currentDestId }
                val topShell = binding?.missaTopShell
                val focused = currentFocus
                val focusAlreadyInTopBar = topShell != null && focused != null && isViewDescendantOf(focused, topShell)
                if (isPrimaryUniverse && topShell?.isVisible == true && !focusAlreadyInTopBar) {
                    val targetBtn = activeTopUniverseButton ?: universeButtonByDestId[currentDestId]
                    if (targetBtn?.requestFocus() == true) {
                        return@attachBackPressedCallback
                    }
                }
            }
            runDefault()
        }

        // Start the download queue
        DownloadQueueManager.init(this)
    }

    /** Biometric stuff **/
    override fun onAuthenticationSuccess() {
        // make background (nav host fragment) visible again
        binding?.navHostFragment?.isInvisible = false
    }

    override fun onAuthenticationError() {
        finish()
    }

    suspend fun checkGithubConnectivity(): Boolean {
        return try {
            app.get(
                "https://raw.githubusercontent.com/recloudstream/.github/master/connectivitycheck",
                timeout = 5
            ).text.trim() == "ok"
        } catch (t: Throwable) {
            false
        }
    }
}
