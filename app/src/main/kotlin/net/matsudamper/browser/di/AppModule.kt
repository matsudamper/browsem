package net.matsudamper.browser.di

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import mozilla.components.lib.publicsuffixlist.PublicSuffixList
import net.matsudamper.browser.BackgroundSessionSuspender
import net.matsudamper.browser.BrowserTabPageServices
import net.matsudamper.browser.BrowserViewModel
import net.matsudamper.browser.CustomTabBrowserViewModel
import net.matsudamper.browser.CustomTabLaunchRequest
import net.matsudamper.browser.CustomTabProfileDeletionNotifier
import net.matsudamper.browser.CustomTabsWarmupStore
import net.matsudamper.browser.DownloadWorker
import net.matsudamper.browser.ExtensionRuntimeCoordinator
import net.matsudamper.browser.GeckoDownloadManager
import net.matsudamper.browser.GeckoRuntimeInitializer
import net.matsudamper.browser.MainBrowserSessionHolder
import net.matsudamper.browser.MainStartupViewModel
import net.matsudamper.browser.VisibleWebApks
import net.matsudamper.browser.WebApkHostActivity
import net.matsudamper.browser.WebAppApkInstaller
import net.matsudamper.browser.WebAppApkUpdateWorker
import net.matsudamper.browser.WebAppApkUpdater
import net.matsudamper.browser.WebAppBrowserViewModel
import net.matsudamper.browser.WebAppLaunchRequest
import net.matsudamper.browser.WebAppRenamer
import net.matsudamper.browser.WebAppShortcutManager
import net.matsudamper.browser.WebAuthnCompatStartup
import net.matsudamper.browser.WebExtensionActionController
import net.matsudamper.browser.bitwardenrequest.BitwardenRequestScreenParams
import net.matsudamper.browser.bitwardenrequest.BitwardenRequestStore
import net.matsudamper.browser.bitwardenrequest.BitwardenRequestViewModel
import net.matsudamper.browser.camera.GeckoCameraController
import net.matsudamper.browser.data.BackupRepository
import net.matsudamper.browser.data.ProfileRepository
import net.matsudamper.browser.data.ProfileRepositoryImpl
import net.matsudamper.browser.data.SettingsRepository
import net.matsudamper.browser.data.SiteSettingsRepository
import net.matsudamper.browser.data.TabGroupRepository
import net.matsudamper.browser.data.TabGroupRepositoryImpl
import net.matsudamper.browser.data.TabRepository
import net.matsudamper.browser.data.WebAppId
import net.matsudamper.browser.data.WebAppRepository
import net.matsudamper.browser.data.address.AddressRepository
import net.matsudamper.browser.data.crashlog.CrashLogRepository
import net.matsudamper.browser.data.download.DownloadRepository
import net.matsudamper.browser.data.forminput.FormInputOrigin
import net.matsudamper.browser.data.forminput.FormInputRepository
import net.matsudamper.browser.data.history.HistoryRepository
import net.matsudamper.browser.data.websuggestion.HttpWebSuggestionRepository
import net.matsudamper.browser.data.websuggestion.WebSuggestionRepository
import net.matsudamper.browser.feature.addressautofill.AddressAutofillCoordinator
import net.matsudamper.browser.feature.addressautofill.AddressAutofillWebExtension
import net.matsudamper.browser.feature.bitwardenrequest.BitwardenRequestWebExtension
import net.matsudamper.browser.feature.devtools.DevToolsWebExtension
import net.matsudamper.browser.feature.findinpage.FindInPageWebExtension
import net.matsudamper.browser.feature.forminputautofill.FormInputAutofillCoordinator
import net.matsudamper.browser.feature.forminputautofill.FormInputAutofillWebExtension
import net.matsudamper.browser.feature.media.MediaWebExtension
import net.matsudamper.browser.feature.mocklocation.MockLocationWebExtension
import net.matsudamper.browser.feature.networklog.NetworkLogStore
import net.matsudamper.browser.feature.networklog.NetworkLogWebExtension
import net.matsudamper.browser.feature.themecolor.ThemeColorWebExtension
import net.matsudamper.browser.feature.translatorapi.TranslatorApiWebExtension
import net.matsudamper.browser.feature.twittershare.TwitterShareWebExtension
import net.matsudamper.browser.feature.viewportscale.ViewportScaleWebExtension
import net.matsudamper.browser.feature.webapk.WebApkManager
import net.matsudamper.browser.feature.webauthncompat.WebAuthnCompatWebExtension
import net.matsudamper.browser.feature.websharefiles.WebShareFilesWebExtension
import net.matsudamper.browser.isGrantedToApp
import net.matsudamper.browser.screen.addresses.AddressEditScreenViewModel
import net.matsudamper.browser.screen.addresses.AddressesScreenViewModel
import net.matsudamper.browser.screen.backup.BackupProgressViewModel
import net.matsudamper.browser.screen.browser.BrowserScreenViewModel
import net.matsudamper.browser.screen.browser.WebAppScreenViewModel
import net.matsudamper.browser.screen.crashlog.CrashLogDetailScreenViewModel
import net.matsudamper.browser.screen.crashlog.CrashLogsScreenViewModel
import net.matsudamper.browser.screen.downloads.DownloadManagementScreenViewModel
import net.matsudamper.browser.screen.extensions.ExtensionSettingsScreenViewModel
import net.matsudamper.browser.screen.extensions.ExtensionsScreenViewModel
import net.matsudamper.browser.screen.history.HistoryScreenViewModel
import net.matsudamper.browser.screen.settings.SettingsScreenViewModel
import net.matsudamper.browser.screen.settings.WebAuthnSettingsUpdateQueue
import net.matsudamper.browser.screen.siteforminput.SiteFormInputFieldScreenViewModel
import net.matsudamper.browser.screen.siteforminput.SiteFormInputPathScreenViewModel
import net.matsudamper.browser.screen.siteforminput.SiteFormInputPathsScreenViewModel
import net.matsudamper.browser.screen.sitesettings.SiteSettingsListScreenViewModel
import net.matsudamper.browser.screen.sitesettings.SiteSettingsScreenParams
import net.matsudamper.browser.screen.sitesettings.SiteSettingsScreenViewModel
import net.matsudamper.browser.screen.tab.TabsScreenViewModel
import net.matsudamper.browser.screen.webapp.WebAppSettingsScreenViewModel
import net.matsudamper.browser.screen.webapp.WebAppsScreenViewModel
import net.matsudamper.browser.translate.PageTranslationWebExtension
import net.matsudamper.browser.translate.TranslationProviderTranslatorApiEngines
import org.koin.android.annotation.KoinWorker
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.Configuration
import org.koin.core.annotation.Factory
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinApplication
import org.koin.core.annotation.KoinViewModel
import org.koin.core.annotation.Module
import org.koin.core.annotation.Qualifier
import org.koin.core.annotation.Single
import org.mozilla.geckoview.GeckoRuntime

@KoinApplication
class BrowserKoinApplication

/**
 * 定義関数はこのクラスと同じパッケージに置く。別パッケージへ移すと ComponentScan から外れる。
 */
@Module
@ComponentScan
@Configuration
class BrowserAppModule

@Single
internal fun mainBrowserSessionHolder(): MainBrowserSessionHolder = MainBrowserSessionHolder()

@Single
internal fun backupRepository(context: Context): BackupRepository = BackupRepository(context)

@Single
internal fun settingsRepository(context: Context): SettingsRepository = SettingsRepository(context)

@Single
internal fun siteSettingsRepository(context: Context): SiteSettingsRepository = SiteSettingsRepository(context)

@Single
internal fun geckoCameraController(
    context: Context,
    applicationCoroutineScope: CoroutineScope,
): GeckoCameraController = GeckoCameraController(context = context, mainScope = applicationCoroutineScope)

@Single
internal fun tabRepository(context: Context): TabRepository = TabRepository(context)

@Single
internal fun tabGroupRepository(context: Context): TabGroupRepository = TabGroupRepositoryImpl(context)

@Single
internal fun profileRepository(context: Context): ProfileRepository = ProfileRepositoryImpl(context)

@Single
internal fun historyRepository(context: Context): HistoryRepository = HistoryRepository(context)

@Single
internal fun downloadRepository(context: Context): DownloadRepository = DownloadRepository(context)

@Single
internal fun addressRepository(context: Context): AddressRepository = AddressRepository(context)

@Single
internal fun formInputRepository(context: Context): FormInputRepository = FormInputRepository(context)

@Single
internal fun crashLogRepository(context: Context): CrashLogRepository = CrashLogRepository(context)

@Single
internal fun webAppRepository(context: Context): WebAppRepository = WebAppRepository(context)

@Single
internal fun webSuggestionRepository(): WebSuggestionRepository = HttpWebSuggestionRepository()

// プロセスと同じ寿命で動く CoroutineScope。GeckoRuntime に紐づく delegate など、
// 画面より長く生きる処理から共有する。
@Single
internal fun applicationCoroutineScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

@Single
internal fun addressAutofillWebExtension(): AddressAutofillWebExtension = AddressAutofillWebExtension()

@Single
internal fun formInputAutofillWebExtension(): FormInputAutofillWebExtension = FormInputAutofillWebExtension()

@Single
internal fun webAuthnCompatWebExtension(): WebAuthnCompatWebExtension = WebAuthnCompatWebExtension()

@Single
internal fun webAuthnSettingsUpdateQueue(
    applicationCoroutineScope: CoroutineScope,
): WebAuthnSettingsUpdateQueue = WebAuthnSettingsUpdateQueue(applicationCoroutineScope)

@Single
internal fun pageTranslationWebExtension(
    crashLogRepository: CrashLogRepository,
): PageTranslationWebExtension = PageTranslationWebExtension(crashLogRepository)

@Single
internal fun addressAutofillCoordinator(
    addressAutofillWebExtension: AddressAutofillWebExtension,
): AddressAutofillCoordinator = AddressAutofillCoordinator(addressAutofillWebExtension)

@Factory
internal fun formInputAutofillCoordinator(
    formInputAutofillWebExtension: FormInputAutofillWebExtension,
): FormInputAutofillCoordinator = FormInputAutofillCoordinator(formInputAutofillWebExtension)

@Single
internal fun geckoRuntimeInitializer(
    context: Context,
    settingsRepository: SettingsRepository,
    addressRepository: AddressRepository,
    addressAutofillWebExtension: AddressAutofillWebExtension,
    formInputAutofillWebExtension: FormInputAutofillWebExtension,
    pageTranslationWebExtension: PageTranslationWebExtension,
    webAuthnCompatWebExtension: WebAuthnCompatWebExtension,
    addressAutofillCoordinator: AddressAutofillCoordinator,
    applicationCoroutineScope: CoroutineScope,
): GeckoRuntimeInitializer {
    return GeckoRuntimeInitializer(
        context = context,
        settingsRepository = settingsRepository,
        addressRepository = addressRepository,
        addressAutofillWebExtension = addressAutofillWebExtension,
        formInputAutofillWebExtension = formInputAutofillWebExtension,
        pageTranslationWebExtension = pageTranslationWebExtension,
        webAuthnCompatWebExtension = webAuthnCompatWebExtension,
        addressAutofillCoordinator = addressAutofillCoordinator,
        autocompleteCoroutineScope = applicationCoroutineScope,
    )
}

// 本体とカスタムタブは別 Activity のタブ管理を持つ。プロファイル削除を両方へ届ける。
@Single
internal fun customTabProfileDeletionNotifier(): CustomTabProfileDeletionNotifier {
    return CustomTabProfileDeletionNotifier()
}

// カスタムタブのプリウォームはプロセス生存中いつでも来るため single で持つ。
@Single
internal fun customTabsWarmupStore(
    geckoRuntimeInitializer: GeckoRuntimeInitializer,
    webAuthnCompatWebExtension: WebAuthnCompatWebExtension,
    profileRepository: ProfileRepository,
): CustomTabsWarmupStore {
    return CustomTabsWarmupStore(
        geckoRuntimeInitializer = geckoRuntimeInitializer,
        webAuthnCompatWebExtension = webAuthnCompatWebExtension,
        profileRepository = profileRepository,
    )
}

// 初期化は GeckoRuntimeInitializer が行う。ここでは初期化済みのインスタンスを配るだけにする。
@Single
internal fun geckoRuntime(geckoRuntimeInitializer: GeckoRuntimeInitializer): GeckoRuntime {
    return geckoRuntimeInitializer.requireInitialized()
}

// 拡張機能はプロセスに1つの GeckoRuntime に対してインストールするため single で管理する。
@Single
internal fun themeColorWebExtension(runtime: GeckoRuntime): ThemeColorWebExtension {
    return ThemeColorWebExtension().also { it.install(runtime) }
}

@Single
internal fun mediaWebExtension(
    context: Context,
    runtime: GeckoRuntime,
    crashLogRepository: CrashLogRepository,
): MediaWebExtension {
    return MediaWebExtension(
        context = context,
        onPlaybackDiagnostic = { tag, title, body ->
            crashLogRepository.saveSync(tag = tag, title = title, body = body)
        },
    ).also { it.install(runtime) }
}

@Single
internal fun backgroundSessionSuspender(
    mediaWebExtension: MediaWebExtension,
): BackgroundSessionSuspender {
    return BackgroundSessionSuspender(mediaWebExtension).also { suspender ->
        mediaWebExtension.onSessionActivated = { session ->
            suspender.noteSessionActivated(session)
        }
        mediaWebExtension.addBackgroundPlaybackStoppedListener { session ->
            suspender.onPlaybackStopped(session)
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(suspender)
    }
}

@Single
internal fun findInPageWebExtension(runtime: GeckoRuntime): FindInPageWebExtension {
    return FindInPageWebExtension().also { it.install(runtime) }
}

@Single
internal fun devToolsWebExtension(runtime: GeckoRuntime): DevToolsWebExtension {
    return DevToolsWebExtension().also { it.install(runtime) }
}

@Single
internal fun mockLocationWebExtension(runtime: GeckoRuntime): MockLocationWebExtension {
    return MockLocationWebExtension().also { it.install(runtime) }
}

// 通信ログはランタイム単位で収集するため、ストア・拡張機能ともに single で管理する。
@Single
internal fun networkLogStore(): NetworkLogStore = NetworkLogStore()

@Single
internal fun networkLogWebExtension(store: NetworkLogStore, runtime: GeckoRuntime): NetworkLogWebExtension {
    return NetworkLogWebExtension(store).also { it.install(runtime) }
}

@Single
internal fun viewportScaleWebExtension(runtime: GeckoRuntime): ViewportScaleWebExtension {
    return ViewportScaleWebExtension().also { it.install(runtime) }
}

@Single
internal fun twitterShareWebExtension(runtime: GeckoRuntime): TwitterShareWebExtension {
    return TwitterShareWebExtension().also { it.install(runtime) }
}

@Single
internal fun webShareFilesWebExtension(runtime: GeckoRuntime): WebShareFilesWebExtension {
    return WebShareFilesWebExtension().also { it.install(runtime) }
}

@Single
internal fun translatorApiWebExtension(
    settingsRepository: SettingsRepository,
    crashLogRepository: CrashLogRepository,
    runtime: GeckoRuntime,
): TranslatorApiWebExtension {
    val engines = TranslationProviderTranslatorApiEngines(settingsRepository)
    return TranslatorApiWebExtension(
        selectAppEngine = engines::selectAppEngine,
        writeAppLog = { title, body ->
            try {
                crashLogRepository.saveSync(tag = CrashLogRepository.TAG_TRANSLATOR_API, title = title, body = body)
            } catch (error: RuntimeException) {
                Log.w(CrashLogRepository.TAG_TRANSLATOR_API, "Translator API の診断ログの保存に失敗", error)
            }
        },
    ).also { it.install(runtime) }
}

@Single
internal fun bitwardenRequestWebExtension(runtime: GeckoRuntime): BitwardenRequestWebExtension {
    return BitwardenRequestWebExtension().also { it.install(runtime) }
}

@Single
internal fun bitwardenRequestStore(): BitwardenRequestStore = BitwardenRequestStore()

// 拡張機能のツールバーアクションはランタイム単位で受け取るため single
@Single
internal fun webExtensionActionController(runtime: GeckoRuntime): WebExtensionActionController {
    return WebExtensionActionController(
        runtime = runtime,
        builtInActionExtensionIds = setOf(BitwardenRequestWebExtension.EXTENSION_ID),
    )
}

@Single
internal fun extensionRuntimeCoordinator(runtime: GeckoRuntime): ExtensionRuntimeCoordinator {
    return ExtensionRuntimeCoordinator(runtime)
}

// eTLD+1 (基底ドメイン) の算出に使用する Public Suffix List。初回ロードを共有するため single
@Single
internal fun publicSuffixList(context: Context): PublicSuffixList = PublicSuffixList(context)

@Single
internal fun webAppShortcutManager(context: Context): WebAppShortcutManager = WebAppShortcutManager(context)

@Single
internal fun webApkManager(context: Context): WebApkManager {
    return WebApkManager(
        context = context,
        hostActivityClass = WebApkHostActivity::class.java,
    )
}

@Single
internal fun webAppRenamer(
    webAppRepository: WebAppRepository,
    webAppShortcutManager: WebAppShortcutManager,
    webApkManager: WebApkManager,
): WebAppRenamer {
    return WebAppRenamer(
        webAppRepository = webAppRepository,
        webAppShortcutManager = webAppShortcutManager,
        webApkManager = webApkManager,
    )
}

@Single
internal fun visibleWebApks(): VisibleWebApks = VisibleWebApks()

@Factory
internal fun webAppApkUpdater(
    webApkManager: WebApkManager,
    webAppRepository: WebAppRepository,
    visibleWebApks: VisibleWebApks,
): WebAppApkUpdater {
    return WebAppApkUpdater(
        webApkManager = webApkManager,
        webAppRepository = webAppRepository,
        visibleWebApks = visibleWebApks,
    )
}

@Single
internal fun webAppApkInstaller(
    context: Context,
    applicationCoroutineScope: CoroutineScope,
    webApkManager: WebApkManager,
    webAppRepository: WebAppRepository,
    webAppShortcutManager: WebAppShortcutManager,
): WebAppApkInstaller {
    return WebAppApkInstaller(
        applicationContext = context,
        applicationScope = applicationCoroutineScope,
        webApkManager = webApkManager,
        webAppRepository = webAppRepository,
        webAppShortcutManager = webAppShortcutManager,
    )
}

@Factory
internal fun geckoDownloadManager(
    context: Context,
    downloadRepository: DownloadRepository,
): GeckoDownloadManager = GeckoDownloadManager(context, downloadRepository)

@Factory
internal fun webAuthnCompatStartup(
    webAuthnCompatWebExtension: WebAuthnCompatWebExtension,
    runtime: GeckoRuntime,
): WebAuthnCompatStartup {
    return WebAuthnCompatStartup(
        webAuthnCompatWebExtension = webAuthnCompatWebExtension,
        runtime = runtime,
    )
}

@Single
internal fun browserTabPageServices(
    geckoDownloadManager: GeckoDownloadManager,
    siteSettingsRepository: SiteSettingsRepository,
    geckoCameraController: GeckoCameraController,
    settingsRepository: SettingsRepository,
    crashLogRepository: CrashLogRepository,
    webAppShortcutManager: WebAppShortcutManager,
    webAppApkInstaller: WebAppApkInstaller,
    addressRepository: AddressRepository,
    formInputRepository: FormInputRepository,
    addressAutofillCoordinator: AddressAutofillCoordinator,
    formInputAutofillCoordinator: FormInputAutofillCoordinator,
    webExtensionActionController: WebExtensionActionController,
    networkLogStore: NetworkLogStore,
    themeColorWebExtension: ThemeColorWebExtension,
    mediaWebExtension: MediaWebExtension,
    mockLocationWebExtension: MockLocationWebExtension,
    viewportScaleWebExtension: ViewportScaleWebExtension,
    findInPageWebExtension: FindInPageWebExtension,
    twitterShareWebExtension: TwitterShareWebExtension,
    webShareFilesWebExtension: WebShareFilesWebExtension,
    devToolsWebExtension: DevToolsWebExtension,
    networkLogWebExtension: NetworkLogWebExtension,
    pageTranslationWebExtension: PageTranslationWebExtension,
    bitwardenRequestWebExtension: BitwardenRequestWebExtension,
    bitwardenRequestStore: BitwardenRequestStore,
): BrowserTabPageServices {
    return BrowserTabPageServices(
        geckoDownloadManager = geckoDownloadManager,
        siteSettingsRepository = siteSettingsRepository,
        geckoCameraController = geckoCameraController,
        settingsRepository = settingsRepository,
        crashLogRepository = crashLogRepository,
        webAppShortcutManager = webAppShortcutManager,
        webAppApkInstaller = webAppApkInstaller,
        addressRepository = addressRepository,
        formInputRepository = formInputRepository,
        addressAutofillCoordinator = addressAutofillCoordinator,
        formInputAutofillCoordinator = formInputAutofillCoordinator,
        webExtensionActionController = webExtensionActionController,
        networkLogStore = networkLogStore,
        themeColorWebExtension = themeColorWebExtension,
        mediaWebExtension = mediaWebExtension,
        mockLocationWebExtension = mockLocationWebExtension,
        viewportScaleWebExtension = viewportScaleWebExtension,
        findInPageWebExtension = findInPageWebExtension,
        twitterShareWebExtension = twitterShareWebExtension,
        webShareFilesWebExtension = webShareFilesWebExtension,
        devToolsWebExtension = devToolsWebExtension,
        networkLogWebExtension = networkLogWebExtension,
        pageTranslationWebExtension = pageTranslationWebExtension,
        bitwardenRequestWebExtension = bitwardenRequestWebExtension,
        bitwardenRequestStore = bitwardenRequestStore,
    )
}

@KoinViewModel
internal fun bitwardenRequestViewModel(
    @InjectedParam params: BitwardenRequestScreenParams,
    requestStore: BitwardenRequestStore,
    settingsRepository: SettingsRepository,
): BitwardenRequestViewModel {
    return BitwardenRequestViewModel(
        requestId = params.requestId,
        requestStore = requestStore,
        settingsRepository = settingsRepository,
    )
}

@KoinViewModel
internal fun mainStartupViewModel(
    geckoRuntimeInitializer: GeckoRuntimeInitializer,
    webAuthnCompatWebExtension: WebAuthnCompatWebExtension,
): MainStartupViewModel {
    return MainStartupViewModel(
        geckoRuntimeInitializer = geckoRuntimeInitializer,
        webAuthnCompatWebExtension = webAuthnCompatWebExtension,
    )
}

@KoinViewModel
internal fun browserViewModel(
    runtime: GeckoRuntime,
    mediaWebExtension: MediaWebExtension,
    pageServices: BrowserTabPageServices,
    settingsRepository: SettingsRepository,
    tabRepository: TabRepository,
    tabGroupRepository: TabGroupRepository,
    profileRepository: ProfileRepository,
    mockLocationWebExtension: MockLocationWebExtension,
    pageTranslationWebExtension: PageTranslationWebExtension,
    translatorApiWebExtension: TranslatorApiWebExtension,
    siteSettingsRepository: SiteSettingsRepository,
    applicationCoroutineScope: CoroutineScope,
    backgroundSessionSuspender: BackgroundSessionSuspender,
    customTabProfileDeletionNotifier: CustomTabProfileDeletionNotifier,
    mainBrowserSessionHolder: MainBrowserSessionHolder,
    extensionRuntimeCoordinator: ExtensionRuntimeCoordinator,
    webExtensionActionController: WebExtensionActionController,
): BrowserViewModel {
    return BrowserViewModel(
        runtime = runtime,
        mediaWebExtension = mediaWebExtension,
        pageServices = pageServices,
        settingsRepository = settingsRepository,
        tabRepository = tabRepository,
        tabGroupRepository = tabGroupRepository,
        profileRepository = profileRepository,
        mockLocationWebExtension = mockLocationWebExtension,
        pageTranslationWebExtension = pageTranslationWebExtension,
        translatorApiWebExtension = translatorApiWebExtension,
        siteSettingsRepository = siteSettingsRepository,
        applicationScope = applicationCoroutineScope,
        backgroundSessionSuspender = backgroundSessionSuspender,
        customTabProfileDeletionNotifier = customTabProfileDeletionNotifier,
        mainBrowserSessionHolder = mainBrowserSessionHolder,
        extensionRuntimeCoordinator = extensionRuntimeCoordinator,
        webExtensionActionController = webExtensionActionController,
    )
}

@KoinViewModel
internal fun settingsScreenViewModel(
    settingsRepository: SettingsRepository,
    runtime: GeckoRuntime,
    webAuthnCompatWebExtension: WebAuthnCompatWebExtension,
    webAuthnSettingsUpdateQueue: WebAuthnSettingsUpdateQueue,
): SettingsScreenViewModel {
    return SettingsScreenViewModel(
        settingsRepository = settingsRepository,
        runtime = runtime,
        webAuthnCompatWebExtension = webAuthnCompatWebExtension,
        webAuthnSettingsUpdateQueue = webAuthnSettingsUpdateQueue,
    )
}

@KoinViewModel
internal fun siteSettingsListScreenViewModel(
    siteSettingsRepository: SiteSettingsRepository,
): SiteSettingsListScreenViewModel = SiteSettingsListScreenViewModel(siteSettingsRepository)

@KoinViewModel
internal fun siteSettingsScreenViewModel(
    @InjectedParam params: SiteSettingsScreenParams,
    context: Context,
    siteSettingsRepository: SiteSettingsRepository,
    formInputRepository: FormInputRepository,
    geckoRuntime: GeckoRuntime,
    publicSuffixList: PublicSuffixList,
): SiteSettingsScreenViewModel {
    return SiteSettingsScreenViewModel(
        host = params.host,
        formInputOrigin = params.formInputOrigin,
        siteSettingsRepository = siteSettingsRepository,
        formInputRepository = formInputRepository,
        geckoRuntime = geckoRuntime,
        publicSuffixList = publicSuffixList,
        isGrantedToApp = { it.isGrantedToApp(context) },
        securityInfo = params.securityInfo,
    )
}

@KoinViewModel
internal fun siteFormInputPathsScreenViewModel(
    @InjectedParam origin: FormInputOrigin,
    formInputRepository: FormInputRepository,
): SiteFormInputPathsScreenViewModel {
    return SiteFormInputPathsScreenViewModel(
        origin = origin,
        formInputRepository = formInputRepository,
    )
}

@KoinViewModel
internal fun siteFormInputPathScreenViewModel(
    @InjectedParam origin: FormInputOrigin,
    @InjectedParam path: String,
    formInputRepository: FormInputRepository,
): SiteFormInputPathScreenViewModel {
    return SiteFormInputPathScreenViewModel(
        origin = origin,
        path = path,
        formInputRepository = formInputRepository,
    )
}

@KoinViewModel
internal fun siteFormInputFieldScreenViewModel(
    @InjectedParam origin: FormInputOrigin,
    @InjectedParam path: String,
    @InjectedParam fieldKey: String,
    formInputRepository: FormInputRepository,
): SiteFormInputFieldScreenViewModel {
    return SiteFormInputFieldScreenViewModel(
        origin = origin,
        path = path,
        fieldKey = fieldKey,
        formInputRepository = formInputRepository,
    )
}

@KoinViewModel
internal fun historyScreenViewModel(
    historyRepository: HistoryRepository,
    profileRepository: ProfileRepository,
): HistoryScreenViewModel = HistoryScreenViewModel(historyRepository, profileRepository)

@KoinViewModel
internal fun addressesScreenViewModel(addressRepository: AddressRepository): AddressesScreenViewModel {
    return AddressesScreenViewModel(addressRepository)
}

@KoinViewModel
internal fun addressEditScreenViewModel(
    @InjectedParam addressId: Long,
    addressRepository: AddressRepository,
): AddressEditScreenViewModel = AddressEditScreenViewModel(addressRepository, addressId)

@KoinViewModel
internal fun crashLogsScreenViewModel(crashLogRepository: CrashLogRepository): CrashLogsScreenViewModel {
    return CrashLogsScreenViewModel(crashLogRepository)
}

@KoinViewModel
internal fun webAppsScreenViewModel(
    webAppRepository: WebAppRepository,
    profileRepository: ProfileRepository,
    webAppShortcutManager: WebAppShortcutManager,
    webApkManager: WebApkManager,
    webAppApkInstaller: WebAppApkInstaller,
    webAppRenamer: WebAppRenamer,
): WebAppsScreenViewModel {
    return WebAppsScreenViewModel(
        webAppRepository = webAppRepository,
        profileRepository = profileRepository,
        webAppShortcutManager = webAppShortcutManager,
        webApkManager = webApkManager,
        webAppApkInstaller = webAppApkInstaller,
        webAppRenamer = webAppRenamer,
    )
}

@KoinViewModel
internal fun webAppSettingsScreenViewModel(
    @InjectedParam webAppId: WebAppId,
    webAppRepository: WebAppRepository,
    webApkManager: WebApkManager,
    webAppRenamer: WebAppRenamer,
    settingsRepository: SettingsRepository,
): WebAppSettingsScreenViewModel {
    return WebAppSettingsScreenViewModel(
        webAppId = webAppId,
        webAppRepository = webAppRepository,
        webApkManager = webApkManager,
        webAppRenamer = webAppRenamer,
        settingsRepository = settingsRepository,
    )
}

@KoinViewModel
internal fun crashLogDetailScreenViewModel(
    @InjectedParam crashLogId: Long,
    crashLogRepository: CrashLogRepository,
): CrashLogDetailScreenViewModel = CrashLogDetailScreenViewModel(crashLogRepository, crashLogId)

@KoinViewModel
internal fun extensionsScreenViewModel(
    application: Application,
    runtime: GeckoRuntime,
    settingsRepository: SettingsRepository,
    extensionRuntimeCoordinator: ExtensionRuntimeCoordinator,
): ExtensionsScreenViewModel {
    return ExtensionsScreenViewModel(
        application = application,
        runtime = runtime,
        settingsRepository = settingsRepository,
        extensionRuntimeCoordinator = extensionRuntimeCoordinator,
    )
}

@KoinViewModel
internal fun extensionSettingsScreenViewModel(
    @InjectedParam extensionName: String,
    @InjectedParam optionsPageUrl: String,
    runtime: GeckoRuntime,
): ExtensionSettingsScreenViewModel {
    return ExtensionSettingsScreenViewModel(
        extensionName = extensionName,
        optionsPageUrl = optionsPageUrl,
        runtime = runtime,
    )
}

@KoinViewModel
internal fun downloadManagementScreenViewModel(application: Application): DownloadManagementScreenViewModel {
    return DownloadManagementScreenViewModel(application)
}

@KoinViewModel
internal fun backupProgressViewModel(
    @InjectedParam isImport: Boolean,
    backupRepository: BackupRepository,
    mainBrowserSessionHolder: MainBrowserSessionHolder,
    context: Context,
): BackupProgressViewModel = BackupProgressViewModel(
    isImport = isImport,
    backupRepository = backupRepository,
    mainBrowserSession = mainBrowserSessionHolder.find(),
    cancelDownloads = {
        WorkManager.getInstance(context).cancelAllWorkByTag(DownloadWorker.TAG_DOWNLOAD)
    },
)

@KoinViewModel
internal fun tabsScreenViewModel(
    mainBrowserSessionHolder: MainBrowserSessionHolder,
    tabGroupRepository: TabGroupRepository,
    profileRepository: ProfileRepository,
    mediaWebExtension: MediaWebExtension,
): TabsScreenViewModel {
    return TabsScreenViewModel(
        tabStore = mainBrowserSessionHolder.require().tabController,
        tabGroupRepository = tabGroupRepository,
        profileRepository = profileRepository,
        playingTabIds = mediaWebExtension.playingTabIds,
    )
}

@KoinViewModel
internal fun browserScreenViewModel(
    @InjectedParam screenTabId: String,
    mainBrowserSessionHolder: MainBrowserSessionHolder,
    historyRepository: HistoryRepository,
    settingsRepository: SettingsRepository,
    webSuggestionRepository: WebSuggestionRepository,
    webAppRepository: WebAppRepository,
    tabGroupRepository: TabGroupRepository,
    profileRepository: ProfileRepository,
): BrowserScreenViewModel {
    val mainBrowserSession = mainBrowserSessionHolder.require()
    val tabController = mainBrowserSession.tabController
    return BrowserScreenViewModel(
        historyRepository = historyRepository,
        settingsRepository = settingsRepository,
        webSuggestionRepository = webSuggestionRepository,
        webAppRepository = webAppRepository,
        tabGroupRepository = tabGroupRepository,
        profileRepository = profileRepository,
        browserTabsFlow = tabController.tabStoreState
            .map { tabController.tabs.toList() }
            .distinctUntilChanged(),
        screenTabId = screenTabId,
        externalTabIdsFlow = mainBrowserSession.externalTabIds,
        externalTabInitialUrlsFlow = mainBrowserSession.externalTabInitialUrls,
    )
}

@KoinViewModel
internal fun customTabBrowserViewModel(
    @InjectedParam launchRequest: CustomTabLaunchRequest,
    tabRepository: TabRepository,
    runtime: GeckoRuntime,
    settingsRepository: SettingsRepository,
    historyRepository: HistoryRepository,
    webSuggestionRepository: WebSuggestionRepository,
    webAppRepository: WebAppRepository,
    customTabsWarmupStore: CustomTabsWarmupStore,
    mediaWebExtension: MediaWebExtension,
    pageServices: BrowserTabPageServices,
    webAuthnCompatStartup: WebAuthnCompatStartup,
    pageTranslationWebExtension: PageTranslationWebExtension,
    translatorApiWebExtension: TranslatorApiWebExtension,
    applicationCoroutineScope: CoroutineScope,
    backgroundSessionSuspender: BackgroundSessionSuspender,
    profileRepository: ProfileRepository,
    customTabProfileDeletionNotifier: CustomTabProfileDeletionNotifier,
): CustomTabBrowserViewModel {
    return CustomTabBrowserViewModel(
        tabRepository = tabRepository,
        runtime = runtime,
        launchRequest = launchRequest,
        settingsRepository = settingsRepository,
        historyRepository = historyRepository,
        webSuggestionRepository = webSuggestionRepository,
        webAppRepository = webAppRepository,
        customTabsWarmupStore = customTabsWarmupStore,
        mediaWebExtension = mediaWebExtension,
        pageServices = pageServices,
        webAuthnCompatStartup = webAuthnCompatStartup,
        pageTranslationWebExtension = pageTranslationWebExtension,
        translatorApiWebExtension = translatorApiWebExtension,
        applicationScope = applicationCoroutineScope,
        backgroundSessionSuspender = backgroundSessionSuspender,
        profileRepository = profileRepository,
        profileDeletionNotifier = customTabProfileDeletionNotifier,
    )
}

@KoinViewModel
internal fun webAppBrowserViewModel(
    @InjectedParam launchRequest: WebAppLaunchRequest,
    tabRepository: TabRepository,
    webAppRepository: WebAppRepository,
    settingsRepository: SettingsRepository,
    profileRepository: ProfileRepository,
    webAppShortcutManager: WebAppShortcutManager,
    webApkManager: WebApkManager,
    runtime: GeckoRuntime,
    mediaWebExtension: MediaWebExtension,
    pageServices: BrowserTabPageServices,
    webAuthnCompatStartup: WebAuthnCompatStartup,
    pageTranslationWebExtension: PageTranslationWebExtension,
    translatorApiWebExtension: TranslatorApiWebExtension,
    applicationCoroutineScope: CoroutineScope,
    backgroundSessionSuspender: BackgroundSessionSuspender,
): WebAppBrowserViewModel {
    return WebAppBrowserViewModel(
        launchRequest = launchRequest,
        tabRepository = tabRepository,
        webAppRepository = webAppRepository,
        settingsRepository = settingsRepository,
        profileRepository = profileRepository,
        webAppShortcutManager = webAppShortcutManager,
        webApkManager = webApkManager,
        runtime = runtime,
        mediaWebExtension = mediaWebExtension,
        pageServices = pageServices,
        webAuthnCompatStartup = webAuthnCompatStartup,
        pageTranslationWebExtension = pageTranslationWebExtension,
        translatorApiWebExtension = translatorApiWebExtension,
        applicationScope = applicationCoroutineScope,
        backgroundSessionSuspender = backgroundSessionSuspender,
    )
}

@KoinViewModel
internal fun webAppScreenViewModel(
    historyRepository: HistoryRepository,
    settingsRepository: SettingsRepository,
    webSuggestionRepository: WebSuggestionRepository,
    webAppRepository: WebAppRepository,
): WebAppScreenViewModel {
    return WebAppScreenViewModel(
        historyRepository = historyRepository,
        settingsRepository = settingsRepository,
        webSuggestionRepository = webSuggestionRepository,
        webAppRepository = webAppRepository,
    )
}

// Compiler Plugin 1.2.1 は関数の Worker 定義に検索用のクラス名を補わないため、明示する。
@KoinWorker
@Qualifier(DownloadWorker::class)
internal fun downloadWorker(
    context: Context,
    workerParameters: WorkerParameters,
    geckoRuntimeInitializer: GeckoRuntimeInitializer,
): DownloadWorker = DownloadWorker(context, workerParameters, geckoRuntimeInitializer)

@KoinWorker
@Qualifier(WebAppApkUpdateWorker::class)
internal fun webAppApkUpdateWorker(
    context: Context,
    workerParameters: WorkerParameters,
    webAppApkUpdater: WebAppApkUpdater,
): WebAppApkUpdateWorker = WebAppApkUpdateWorker(context, workerParameters, webAppApkUpdater)
