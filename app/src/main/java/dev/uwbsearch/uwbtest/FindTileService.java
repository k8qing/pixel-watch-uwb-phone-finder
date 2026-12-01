package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.content.pm.PackageManager;
import android.util.Log;

import androidx.concurrent.futures.ResolvableFuture;
import androidx.wear.protolayout.ActionBuilders;
import androidx.wear.protolayout.ColorBuilders;
import androidx.wear.protolayout.DimensionBuilders;
import androidx.wear.protolayout.LayoutElementBuilders;
import androidx.wear.protolayout.ModifiersBuilders;
import androidx.wear.protolayout.ResourceBuilders;
import androidx.wear.protolayout.TimelineBuilders;
import androidx.wear.tiles.RequestBuilders;
import androidx.wear.tiles.TileBuilders;
import androidx.wear.tiles.TileService;

import com.google.common.util.concurrent.ListenableFuture;

/**
 * "Find phone" tile (the Wear OS widget). Static: one fixed layout with no background work;
 * the system re-fetches it now and then (see tile()) so it never gets stuck blank. Tapping it opens the app and starts a search right away.
 * It mirrors the app's idle screen: same artwork proportions, same label, font and weight.
 */
public class FindTileService extends TileService {

    private static final String IMG_SHAPE = "shape";
    /** Cookie radius in tile_shape.xml's 120-unit viewport. */
    private static final float ART_COOKIE_RADIUS = 40f;
    private static final float ART_VIEWPORT = 120f;
    /** How long a fetched tile counts as fresh (see tile()). */
    private static final long REFRESH_MS = 10 * 60 * 1000L;

    /** Asks the system to re-fetch the tile (e.g. after the app was force-stopped or updated). */
    static void requestRefresh(Context ctx) {
        try {
            TileService.getUpdater(ctx).requestUpdate(FindTileService.class);
        } catch (Exception e) {
            Log.w(RangingRunner.TAG, "tile refresh request failed", e);
        }
    }

    @Override
    protected ListenableFuture<TileBuilders.Tile> onTileRequest(RequestBuilders.TileRequest request) {
        Log.i(RangingRunner.TAG, "tile requested");
        TileBuilders.Tile tile;
        try {
            tile = buildTile(request);
        } catch (RuntimeException e) {
            // Never hand the system nothing: a plain label still works and still opens the app.
            Log.w(RangingRunner.TAG, "tile build failed, using fallback", e);
            tile = fallbackTile();
        }
        return done(tile);
    }

    private TileBuilders.Tile buildTile(RequestBuilders.TileRequest request) {
        Palette.setSeed(Palette.systemSeed(this)); // same watch color theme as the app
        float screenDp = Math.min(request.getDeviceConfiguration().getScreenWidthDp(),
                request.getDeviceConfiguration().getScreenHeightDp());
        float halfDp = screenDp / 2f;
        // Size the artwork so the cookie has the same radius as the app's idle cookie.
        float cookieDp = ProximityView.IDLE_RADIUS_TO_HALF_SCREEN * halfDp;
        float imageDp = cookieDp * ART_VIEWPORT / ART_COOKIE_RADIUS;

        LayoutElementBuilders.Text label = new LayoutElementBuilders.Text.Builder()
                .setText("Find phone")
                .setFontStyle(new LayoutElementBuilders.FontStyle.Builder()
                        .setPreferredFontFamilies(Ui.FONT_FAMILY,
                                LayoutElementBuilders.FontStyle.ROBOTO_FLEX_FONT)
                        .setSize(DimensionBuilders.sp(ProximityView.LABEL_TO_HALF_SCREEN * halfDp))
                        .setSettings(
                                LayoutElementBuilders.FontSetting.weight(Ui.W_LABEL),
                                LayoutElementBuilders.FontSetting.roundness(Ui.ROUNDNESS))
                        .setColor(ColorBuilders.argb(Palette.onAccent(true)))
                        .build())
                .build();

        LayoutElementBuilders.Box root = new LayoutElementBuilders.Box.Builder()
                .setWidth(DimensionBuilders.expand())
                .setHeight(DimensionBuilders.expand())
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                .setModifiers(findModifiers())
                .addContent(new LayoutElementBuilders.Image.Builder()
                        .setResourceId(IMG_SHAPE)
                        .setWidth(DimensionBuilders.dp(imageDp))
                        .setHeight(DimensionBuilders.dp(imageDp))
                        // The artwork is one color at different opacities, so tinting it with
                        // the theme color keeps the halo/ring look in any theme.
                        .setColorFilter(new LayoutElementBuilders.ColorFilter.Builder()
                                .setTint(ColorBuilders.argb(Palette.neutral(true)))
                                .build())
                        .build())
                .addContent(label)
                .build();
        return tile(root);
    }

    /** Text-only tile, used only if building the normal one ever throws. */
    private TileBuilders.Tile fallbackTile() {
        return tile(new LayoutElementBuilders.Box.Builder()
                .setWidth(DimensionBuilders.expand())
                .setHeight(DimensionBuilders.expand())
                .setModifiers(findModifiers())
                .addContent(new LayoutElementBuilders.Text.Builder().setText("Find phone").build())
                .build());
    }

    private TileBuilders.Tile tile(LayoutElementBuilders.LayoutElement root) {
        return new TileBuilders.Tile.Builder()
                .setResourcesVersion(resourcesVersion())
                // The layout never changes, but the watch's tile renderer runs in its own process
                // and gets restarted to free memory. With no freshness interval the system never
                // re-fetches the tile after that and keeps showing it blank. A re-fetch is cheap
                // (fixed layout, no work) and only happens while tiles are on screen.
                .setFreshnessIntervalMillis(REFRESH_MS)
                .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(root))
                .build();
    }

    /** Tapping anywhere opens the app and starts a search. */
    private ModifiersBuilders.Modifiers findModifiers() {
        ActionBuilders.LaunchAction startSearch = new ActionBuilders.LaunchAction.Builder()
                .setAndroidActivity(new ActionBuilders.AndroidActivity.Builder()
                        .setPackageName(getPackageName())
                        .setClassName(MainActivity.class.getName())
                        .addKeyToExtraMapping("find",
                                new ActionBuilders.AndroidBooleanExtra.Builder().setValue(true).build())
                        .build())
                .build();
        return new ModifiersBuilders.Modifiers.Builder()
                .setClickable(new ModifiersBuilders.Clickable.Builder()
                        .setId("find")
                        .setOnClick(startSearch)
                        .build())
                .setSemantics(new ModifiersBuilders.Semantics.Builder()
                        .setContentDescription("Find phone")
                        .build())
                .build();
    }

    @Override
    protected ListenableFuture<ResourceBuilders.Resources> onTileResourcesRequest(
            RequestBuilders.ResourcesRequest request) {
        Log.i(RangingRunner.TAG, "tile resources requested");
        return done(new ResourceBuilders.Resources.Builder()
                .setVersion(resourcesVersion())
                .addIdToImageMapping(IMG_SHAPE, new ResourceBuilders.ImageResource.Builder()
                        .setAndroidResourceByResId(new ResourceBuilders.AndroidImageResourceByResId.Builder()
                                .setResourceId(R.drawable.tile_shape)
                                .build())
                        .build())
                .build());
    }

    /** Changes with every install, so the system never reuses artwork cached from an old build. */
    private String resourcesVersion() {
        try {
            return String.valueOf(getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime);
        } catch (PackageManager.NameNotFoundException e) {
            return "1";
        }
    }

    private static <T> ListenableFuture<T> done(T value) {
        ResolvableFuture<T> f = ResolvableFuture.create();
        f.set(value);
        return f;
    }
}
