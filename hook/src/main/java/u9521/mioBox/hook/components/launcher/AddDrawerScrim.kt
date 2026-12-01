package u9521.mioBox.hook.components.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import u9521.mioBox.config.deobfuscation.DexQueries
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.components.launcher.drawerscrim.CLASS_SHELF_SCRIM_VIEW
import u9521.mioBox.hook.components.launcher.drawerscrim.DrawerForegroundStyler
import u9521.mioBox.hook.components.launcher.drawerscrim.DrawerScrimHandles
import u9521.mioBox.hook.components.launcher.drawerscrim.DrawerScrimPalette
import u9521.mioBox.hook.components.launcher.drawerscrim.DrawerScrimRenderer
import u9521.mioBox.hook.components.launcher.drawerscrim.resolveDrawerScrimHandles
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.hookAllConstructors
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import u9521.mioBox.hook.kernel.ReloadPolicy

/**
 * com.zte.mifavor.launcher: adds an AOSP-style app drawer scrim (34dp blur radius,
 * dynamic frosted scrim or balanced translucent fallback, and scrim-contrasting foreground/SysUI).
 */
object AddDrawerScrim : FeaturePlugin<ConfigSnapshot> {
    private const val SYSUI_LIGHT_ICONS = 10 // clear LIGHT_NAVIGATION_BAR | LIGHT_STATUS_BAR
    private const val SYSUI_DARK_ICONS = 5   // set LIGHT_NAVIGATION_BAR | LIGHT_STATUS_BAR

    override val id: String = "AddDrawerScrim"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.RESTART_HOST
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Launcher.addDrawerScrim)
    override val dexQueries: Set<String> = setOf(
        DexQueries.LAUNCHER_ALL_APPS_STATE,
        DexQueries.LAUNCHER_STATE_MANAGER_GET_STATE,
        DexQueries.LAUNCHER_STATE_MANAGER_GET_TARGET_STATE,
        DexQueries.LAUNCHER_STATE_MANAGER_GET_STABLE_STATE,
        DexQueries.LAUNCHER_ALL_APPS_UPDATE_COLORS,
        DexQueries.LAUNCHER_ALL_APPS_ADAPTER_STYLE,
        DexQueries.LAUNCHER_ALL_APPS_ADAPTER_BIND,
        DexQueries.LAUNCHER_MFV_UTILS_SYSUI_FLAGS,
        DexQueries.LAUNCHER_TEXT_SHADOW_HELPER,
        DexQueries.LAUNCHER_BUBBLE_TEXT_COLOR_FIELD,
        DexQueries.LAUNCHER_BUBBLE_TEXT_COLOR_LIST_FIELD,
        DexQueries.LAUNCHER_BUBBLE_TEXT_ALPHA_FIELD,
    )

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Launcher.addDrawerScrim]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Launcher.addDrawerScrim]) return
        val handles = resolveDrawerScrimHandles(ctx, id) ?: return

        Deopt.methods(ctx.module, ctx.classLoader, CLASS_SHELF_SCRIM_VIEW, "isFullyOpaque", "updateColors", "updateSysUiColors")
        ctx.module.deoptimize(handles.mfvUtilsSysuiFlags)
        ctx.module.deoptimize(handles.textShadowHelper)

        val palette = DrawerScrimPalette(handles)
        val renderer = DrawerScrimRenderer(handles, palette)
        val styler = DrawerForegroundStyler(handles, palette)
        ctx.onDispose { styler.clear(); renderer.clear(); palette.clear() }

        hookDepthController(ctx, handles, palette)
        hookShelfScrimView(ctx, handles, palette, renderer)
        hookSystemUiOverride(ctx, handles, palette, renderer)
        hookForegroundContrast(ctx, handles, styler)
    }

    private fun hookDepthController(ctx: FeatureContext, h: DrawerScrimHandles, palette: DrawerScrimPalette) {
        ctx.hookAllConstructors(h.baseDepthControllerCls) { chain ->
            chain.proceed()
            val instance = chain.thisObject ?: return@hookAllConstructors null
            val launcher = h.depthLauncherField?.get(instance) as? Context ?: return@hookAllConstructors null
            val radius = palette.resolveMaxBlurRadiusPx(launcher)
            runCatching { h.maxBlurRadiusField?.setInt(instance, radius) }
            null
        }

        val refreshScrim: (Any?) -> Unit = { depthCtrl ->
            val launcher = depthCtrl?.let { h.depthLauncherField?.get(it) }
            val scrim = launcher?.let { h.launcherGetScrimView?.invoke(it) } as? View
            scrim?.post {
                runCatching {
                    h.scrimUpdateColors.invoke(scrim)
                    h.scrimUpdateSysUiColors.invoke(scrim)
                    scrim.invalidate()
                }
            }
        }

        listOfNotNull(h.depthSetCrossWindowBlur, h.depthPauseBlurs).forEach { m ->
            ctx.hook(m).intercept { chain ->
                val ret = chain.proceed()
                refreshScrim(chain.thisObject)
                ret
            }
        }
    }

    private fun hookShelfScrimView(
        ctx: FeatureContext,
        h: DrawerScrimHandles,
        palette: DrawerScrimPalette,
        renderer: DrawerScrimRenderer,
    ) {
        ctx.hook(h.scrimUpdateColors).intercept { chain ->
            val ret = chain.proceed()
            val scrim = chain.thisObject as? View ?: return@intercept ret
            renderer.syncShelfScrimColors(scrim, dispatchOpaqueness = true)
            ret
        }

        h.scrimOnDraw?.let { m ->
            ctx.hook(m).intercept { chain ->
                val scrim = chain.thisObject as? View ?: return@intercept chain.proceed()
                val canvas = chain.getArgs().getOrNull(0) as? Canvas ?: return@intercept chain.proceed()
                renderer.ensureShelfRadius(scrim)
                renderer.syncShelfScrimColors(scrim, dispatchOpaqueness = false)
                val launcher = h.scrimLauncherField.get(scrim)
                val drawingFlat = h.scrimDrawingFlatField.getBoolean(scrim)
                if (launcher != null && !drawingFlat && renderer.isDrawerScrimActive(launcher, scrim)) {
                    renderer.drawDoubleLayerDrawerScrim(launcher, scrim, canvas)
                    return@intercept null
                }
                chain.proceed()
            }
        }

        ctx.hook(h.scrimIsFullyOpaque).intercept { chain ->
            val scrim = chain.thisObject as? View ?: return@intercept chain.proceed()
            val launcher = h.scrimLauncherField.get(scrim) ?: return@intercept chain.proceed()
            if (!renderer.isDrawerScrimActive(launcher, scrim)) return@intercept chain.proceed()

            val visible = h.scrimIsVisibleField?.getBoolean(scrim) ?: (scrim.visibility == View.VISIBLE)
            val progress = h.scrimProgressField.getFloat(scrim)
            val opaqueBg = palette.isBackgroundFullyOpaque(scrim.context, renderer.getDepthController(launcher))
            visible && scrim.alpha == 1.0f && progress <= 0.0f && opaqueBg
        }

        ctx.hook(h.scrimUpdateSysUiColors).intercept { chain ->
            val scrim = chain.thisObject as? View ?: return@intercept chain.proceed()
            val launcher = h.scrimLauncherField.get(scrim) ?: return@intercept chain.proceed()
            if (!renderer.isDrawerScrimActive(launcher, scrim)) return@intercept chain.proceed()

            val sysUi = h.launcherGetSysUiController?.invoke(launcher) ?: return@intercept chain.proceed()
            if (renderer.scrimCoversTop(scrim)) {
                val useLightIcons = palette.shouldUseLightSysUiIcons(scrim.context, renderer.getDepthController(launcher))
                h.sysUiSetStateBool?.invoke(sysUi, 1, !useLightIcons)
            } else {
                h.sysUiSetSlotInt?.invoke(sysUi, 1, 0)
            }
            null
        }

        h.scrimReInitUi?.let { m ->
            ctx.hook(m).intercept { chain ->
                val ret = chain.proceed()
                val scrim = chain.thisObject as? View ?: return@intercept ret
                renderer.handleNightModeChangeIfNeeded(scrim)
                ret
            }
        }
    }

    private fun hookSystemUiOverride(
        ctx: FeatureContext,
        h: DrawerScrimHandles,
        palette: DrawerScrimPalette,
        renderer: DrawerScrimRenderer,
    ) {
        ctx.hook(h.mfvUtilsSysuiFlags).intercept { chain ->
            val args = chain.getArgs()
            val launcher = args.getOrNull(2) ?: return@intercept chain.proceed()
            val scrim = h.launcherGetScrimView?.invoke(launcher) as? View ?: return@intercept chain.proceed()
            if (!renderer.isDrawerScrimActive(launcher, scrim)) return@intercept chain.proceed()

            if (!renderer.scrimCoversTop(scrim)) return@intercept 0
            val useLightIcons = palette.shouldUseLightSysUiIcons(scrim.context, renderer.getDepthController(launcher))
            if (useLightIcons) SYSUI_LIGHT_ICONS else SYSUI_DARK_ICONS
        }
    }

    private fun hookForegroundContrast(ctx: FeatureContext, h: DrawerScrimHandles, styler: DrawerForegroundStyler) {
        // BubbleTextView: only iconDisplay == 1 (AllApps icons).
        listOfNotNull(h.bubbleCtor3, h.bubbleSetDisplay).forEach { m ->
            ctx.hook(m).intercept { chain ->
                val ret = chain.proceed()
                val view = chain.thisObject as? TextView
                if (view != null && styler.isAllAppsBubbleIcon(view)) {
                    styler.applyBubbleTextStyle(view)
                }
                ret
            }
        }
        h.bubbleSetTextColorInt?.let { m ->
            ctx.hook(m).intercept { chain ->
                val view = chain.thisObject as? TextView
                if (view != null && styler.isAllAppsBubbleIcon(view)) {
                    styler.applyBubbleTextStyle(view)
                    return@intercept null
                }
                chain.proceed()
            }
        }

        // ActivityAllAppsContainerView#E0(boolean): search box, hint, and sort menu button tint.
        ctx.hook(h.allAppsUpdateColors).intercept { chain ->
            val ret = chain.proceed()
            val container = chain.thisObject as? View ?: return@intercept ret
            styler.applySearchBarStyle(container)
            ret
        }

        // AlphabeticalScroller#onDraw + P6#e(Paint, boolean): unfocused index color and shadow.
        h.scrollerOnDraw?.let { m ->
            ctx.hook(m).intercept { chain ->
                val scroller = chain.thisObject as? View
                styler.activeScroller.set(scroller)
                try {
                    chain.proceed()
                } finally {
                    styler.activeScroller.remove()
                }
            }
        }
        ctx.hook(h.textShadowHelper).intercept { chain ->
            val paint = chain.getArgs().getOrNull(0) as? Paint ?: return@intercept chain.proceed()
            val overrideArgs = styler.resolveScrollerShadowArgs(paint) ?: return@intercept chain.proceed()
            chain.proceed(overrideArgs)
        }

        // BaseAllAppsAdapter#t(TextView, boolean): section headers & recommend icons.
        ctx.hook(h.adapterStyleMethod).intercept { chain ->
            val args = chain.getArgs()
            val tv = args.getOrNull(0) as? TextView ?: return@intercept chain.proceed()
            val isTitle = args.getOrNull(1) as? Boolean ?: false
            styler.applyAdapterTextStyle(tv, isTitle)
            null
        }

        // BaseAllAppsAdapter#onBindViewHolder: regular icons & empty search message.
        ctx.hook(h.adapterBindMethod).intercept { chain ->
            val ret = chain.proceed()
            val holder = chain.getArgs().getOrNull(0) ?: return@intercept ret
            val itemView = h.viewHolderItemViewField?.get(holder) as? View ?: return@intercept ret
            val viewType = (h.viewHolderGetType?.invoke(holder) as? Int) ?: return@intercept ret
            styler.applyBoundItemStyle(itemView, viewType)
            ret
        }

        // WorkPausedCard#a(): title, body, and enable button colors.
        h.workPausedApply?.let { m ->
            ctx.hook(m).intercept { chain ->
                val ret = chain.proceed()
                val card = chain.thisObject as? View ?: return@intercept ret
                styler.applyWorkPausedStyle(card)
                ret
            }
        }

        // AllAppsMenuBarLayout#setInsets(Rect): reserve breathing room below top rounded edge & handle.
        h.allAppsMenuBarSetInsets?.let { m ->
            ctx.hook(m).intercept { chain ->
                val ret = chain.proceed()
                val view = chain.thisObject as? View ?: return@intercept ret
                val rect = chain.getArgs().getOrNull(0) as? Rect ?: return@intercept ret
                styler.applyMenuBarTopMargin(view, rect)
                ret
            }
        }

        // ActivityAllAppsContainerView#shouldContainerScroll(MotionEvent): allow header drag-to-dismiss after scroll.
        h.allAppsShouldContainerScroll?.let { m ->
            ctx.hook(m).intercept { chain ->
                if (chain.proceed() == true) return@intercept true
                val appsView = chain.thisObject as? View ?: return@intercept false
                val ev = chain.getArgs().getOrNull(0) as? MotionEvent ?: return@intercept false
                styler.shouldHeaderContainerScroll(appsView, ev)
            }
        }
    }
}
