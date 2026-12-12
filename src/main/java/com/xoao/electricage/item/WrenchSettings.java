package com.xoao.electricage.item;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.xoao.electricage.catenary.CatenaryRegistry;
import com.xoao.electricage.track.TrackType;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * The wrench settings, serialized into the item's custom NBT data.
 *
 * <p>Missing fields always fall back to defaults: the standard gauge, the soft
 * catenary, a height of 6.5 blocks and no add-on components.</p>
 */
public record WrenchSettings(TrackType trackType, String catenaryId, float height,
                             List<String> specials) {
    public static final String TAG_TRACK_TYPE = "trackType";
    public static final String TAG_CATENARY_ID = "catenaryId";
    public static final String TAG_HEIGHT = "height";
    public static final String TAG_SPECIALS = "specials";

    public static final float DEFAULT_HEIGHT = 6.5F;
    public static final float MIN_HEIGHT = 0.5F;
    public static final float MAX_HEIGHT = 20.0F;

    private static final DecimalFormat HEIGHT_FORMAT =
            new DecimalFormat("0.0####", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private static final int HEIGHT_SCALE = 1_000_000;

    public WrenchSettings {
        trackType = trackType == null ? TrackType.STANDARD : trackType;
        catenaryId = catenaryId == null ? "" : catenaryId;
        height = clampHeight(height);
        specials = specials == null ? List.of() : List.copyOf(specials);
    }

    public WrenchSettings(TrackType trackType, String catenaryId, float height) {
        this(trackType, catenaryId, height, List.of());
    }

    public static WrenchSettings defaults() {
        return new WrenchSettings(TrackType.STANDARD, CatenaryRegistry.defaultId(), DEFAULT_HEIGHT);
    }

    public static WrenchSettings read(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return defaults();
        }
        CompoundTag tag = data.copyTag();
        TrackType trackType = TrackType.byName(tag.getString(TAG_TRACK_TYPE), TrackType.STANDARD);
        String catenaryId = tag.getString(TAG_CATENARY_ID);
        if (catenaryId.isEmpty()) {
            catenaryId = CatenaryRegistry.defaultId();
        }
        float height = tag.contains(TAG_HEIGHT) ? tag.getFloat(TAG_HEIGHT) : DEFAULT_HEIGHT;
        List<String> specials = new ArrayList<>();
        for (String id : tag.getString(TAG_SPECIALS).split(",")) {
            String trimmed = id.trim();
            if (!trimmed.isEmpty()) {
                specials.add(trimmed);
            }
        }
        return new WrenchSettings(trackType, catenaryId, height, specials);
    }

    public static void write(ItemStack stack, WrenchSettings settings) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        tag.putString(TAG_TRACK_TYPE, settings.trackType().name());
        tag.putString(TAG_CATENARY_ID, settings.catenaryId());
        tag.putFloat(TAG_HEIGHT, settings.height());
        tag.putString(TAG_SPECIALS, String.join(",", settings.specials()));
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public int heightMicro() {
        return Math.round(this.height * HEIGHT_SCALE);
    }

    public static float fromMicro(int micro) {
        return clampHeight(micro / (float) HEIGHT_SCALE);
    }

    public static float clampHeight(float height) {
        float clamped = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, height));
        return Math.round(clamped * HEIGHT_SCALE) / (float) HEIGHT_SCALE;
    }

    public static String formatHeight(float height) {
        return HEIGHT_FORMAT.format(clampHeight(height));
    }

    public String formattedHeight() {
        return formatHeight(this.height);
    }
}
