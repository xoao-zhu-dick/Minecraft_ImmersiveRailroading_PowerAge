package com.xoao.electricage.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.xoao.electricage.frame.FramePoleBlockEntity;
import com.xoao.electricage.frame.FrameSpanPayload;
import com.xoao.electricage.frame.FrameTrackData;
import com.xoao.electricage.frame.FrameTypeRegistry;
import com.xoao.electricage.frame.FrameTypeRegistry.FrameType;

import cam72cam.immersiverailroading.tile.TileRail;
import cam72cam.immersiverailroading.tile.TileRailBase;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Span table laid out like the spreadsheet: column types on both sides, the
 * five measured values in the middle, and one column per track detected
 * between the two poles. Every value is editable either with the +/- buttons
 * or by typing into its field; the advanced section only appears after the
 * single checkbox beside "[choose] Advanced" is ticked.
 */
public final class FrameSpanScreen extends Screen {
    // Table geometry, in GUI pixels.
    private static final int[] COLS = {0, 60, 102, 144, 350, 392, 434, 494};
    private static final int TABLE_WIDTH = COLS[COLS.length - 1];
    private static final int TITLE_HEIGHT = 18;
    private static final int HEADER_ROW = 16;
    private static final int HEADER_HEIGHT = TITLE_HEIGHT + HEADER_ROW * 5;
    private static final int ROW_HEIGHT = 20;
    private static final int ADVANCED_ROW = 3;
    private static final int NODE_ROW = 1;
    private static final int DIRECTION_ROW = 2;
    private static final int PULL_ROW = 4;
    private static final int CONTACT_ROW = 5;
    private static final int PLATFORM_ROW = 6;
    private static final int NON_ELECTRIC_ROW = 7;
    private static final int TOTAL_ROWS = 8;
    private static final int CELL_BOX_HEIGHT = 14;

    private static final int BLUE = 0xFFDDEBF7;
    private static final int GREEN = 0xFFE2EFDA;
    private static final int YELLOW = 0xFFFFF2CC;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRID = 0xFF808080;
    private static final int TEXT = 0xFF202020;
    private static final int RED = 0xFFC00000;

    private static final int LABEL_X = 5;
    /** Upper fixed rope always sits one block above the lower one. */
    private static final float ROPE_GAP = 1.0F;
    private static final int MINUS_X = 110;
    private static final int BOX_X = 124;
    private static final int BOX_WIDTH = 56;
    private static final int PLUS_X = 182;
    private static final int BUTTON_SIZE = 14;

    private final BlockPos leftColumn;
    private final BlockPos rightColumn;
    private final double spanLength;
    private final List<Row> tracks = new ArrayList<>();

    private float upper;
    private float lower;
    private float shortest;
    private int more;
    private boolean advanced;
    private String leftTypeId;
    private String rightTypeId;

    private EditBox upperBox;
    private EditBox lowerBox;
    private EditBox shortestBox;
    private EditBox moreBox;
    /** Guards the upper/lower boxes while one writes into the other. */
    private boolean syncingBoxes;

    private int left;
    private int top;

    public FrameSpanScreen(BlockPos leftColumn, BlockPos rightColumn, double spanLength,
                           float upper, float lower, float shortest, int more,
                           List<FrameTrackData> savedTracks, String leftTypeId, String rightTypeId) {
        super(Component.translatable("gui.irelectricage.frame.table.title"));
        this.leftColumn = leftColumn.immutable();
        this.rightColumn = rightColumn.immutable();
        this.spanLength = spanLength;
        this.upper = upper;
        this.lower = lower;
        this.shortest = shortest;
        this.more = more;
        this.leftTypeId = leftTypeId == null || leftTypeId.isEmpty()
                ? FrameTypeRegistry.defaultId(FrameTypeRegistry.Kind.COLUMN) : leftTypeId;
        this.rightTypeId = rightTypeId == null || rightTypeId.isEmpty()
                ? FrameTypeRegistry.defaultId(FrameTypeRegistry.Kind.COLUMN) : rightTypeId;
        buildRows(savedTracks == null ? List.of() : savedTracks);
    }

    /** Opens the table on the client for one column of a placed span. */
    public static void open(BlockPos leftColumn, BlockPos rightColumn, double spanLength,
                            float upper, float lower, float shortest, int more,
                            List<FrameTrackData> savedTracks, String leftTypeId, String rightTypeId) {
        Minecraft.getInstance().setScreen(new FrameSpanScreen(leftColumn, rightColumn,
                spanLength, upper, lower, shortest, more, savedTracks, leftTypeId, rightTypeId));
    }

    /**
     * Builds the table columns from the actual world between the two poles.
     * Tracks are numbered with Roman numerals, platforms (continuous non-track
     * blocks at rail height) with Arabic numerals, matching the spreadsheet.
     * Saved values are re-attached by their name so a reopened span keeps its
     * edits even if the scan order changes.
     */
    private void buildRows(List<FrameTrackData> saved) {
        List<Series> detected = detectSeries();
        if (detected.isEmpty()) {
            if (!saved.isEmpty()) {
                for (FrameTrackData data : saved) {
                    this.tracks.add(new Row(data));
                }
                return;
            }
            for (int i = 0; i < 4; i++) {
                this.tracks.add(new Row("-"));
            }
            return;
        }
        int roman = 0;
        int arabic = 0;
        for (Series series : detected) {
            String name = series.platform() ? Integer.toString(++arabic) : roman(++roman);
            FrameTrackData stored = find(saved, name);
            if (stored != null) {
                Row row = new Row(stored);
                row.offset = series.position();
                row.trackX = series.trackX();
                row.trackZ = series.trackZ();
                this.tracks.add(row);
                continue;
            }
            Row row = new Row(name);
            row.offset = series.position();
            row.trackX = series.trackX();
            row.trackZ = series.trackZ();
            if (series.platform()) {
                // A platform column is automatically ticked and carries its
                // measured width in the placeholder-length cell.
                row.platform = true;
                row.blocks = series.width();
            }
            this.tracks.add(row);
        }
    }

    private static FrameTrackData find(List<FrameTrackData> saved, String name) {
        for (FrameTrackData data : saved) {
            if (name.equals(data.name())) {
                return data;
            }
        }
        return null;
    }

    private static final String[] ROMAN = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII",
            "IX", "X", "XI", "XII", "XIII", "XIV", "XV", "XVI", "XVII", "XVIII", "XIX", "XX"};

    private static String roman(int value) {
        return value >= 1 && value <= ROMAN.length ? ROMAN[value - 1] : Integer.toString(value);
    }

    /**
     * Scans the blocks between the two columns and returns one entry per track
     * (Roman numeral) and per platform (Arabic numeral), sorted left to right.
     */
    private List<Series> detectSeries() {
        Level level = Minecraft.getInstance().level;
        World world = level == null ? null : World.get(level);
        if (world == null) {
            return List.of();
        }
        double dx = this.rightColumn.getX() - this.leftColumn.getX();
        double dz = this.rightColumn.getZ() - this.leftColumn.getZ();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-4D) {
            return List.of();
        }
        double axisX = dx / length;
        double axisZ = dz / length;
        double originX = this.leftColumn.getX() + 0.5D;
        double originZ = this.leftColumn.getZ() + 0.5D;

        int minX = Math.min(this.leftColumn.getX(), this.rightColumn.getX()) - 4;
        int maxX = Math.max(this.leftColumn.getX(), this.rightColumn.getX()) + 4;
        int minZ = Math.min(this.leftColumn.getZ(), this.rightColumn.getZ()) - 4;
        int maxZ = Math.max(this.leftColumn.getZ(), this.rightColumn.getZ()) + 4;
        int minY = Math.min(this.leftColumn.getY(), this.rightColumn.getY()) - 3;
        int maxY = Math.max(this.leftColumn.getY(), this.rightColumn.getY()) + 4;

        List<Double> found = new ArrayList<>();
        Map<Double, double[]> centers = new HashMap<>();
        Set<Long> markers = new HashSet<>();
        int railY = Integer.MIN_VALUE;
        try {
            for (int x = minX; x <= maxX; x++) {
                for (int y = minY; y <= maxY; y++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        TileRailBase tile = world.getBlockEntity(new Vec3i(x, y, z), TileRailBase.class);
                        if (tile == null) {
                            continue;
                        }
                        TileRail rail = resolve(tile);
                        if (rail == null || rail.info == null || rail.info.placementInfo == null) {
                            continue;
                        }
                        BlockPos marker = markerOf(rail);
                        if (!markers.add(marker.asLong())) {
                            continue;
                        }
                        // A track running parallel to the span is not crossed by
                        // it and must not become a table column.
                        double yaw = Math.toRadians(rail.info.placementInfo.yaw);
                        double dot = Math.sin(yaw) * axisX + Math.cos(yaw) * axisZ;
                        if (Math.abs(dot) > 0.6D) {
                            continue;
                        }
                        double position = (x + 0.5D - originX) * axisX
                                + (z + 0.5D - originZ) * axisZ;
                        if (position < -2.0D || position > length + 2.0D) {
                            continue;
                        }
                        found.add(position);
                        centers.putIfAbsent(position, new double[]{x + 0.5D, z + 0.5D});
                        if (railY == Integer.MIN_VALUE) {
                            railY = y;
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // A missing IR world or an unusual tile must not break the table.
            return List.of();
        }
        found.sort(Comparator.naturalOrder());
        List<Double> merged = new ArrayList<>();
        for (double position : found) {
            if (merged.isEmpty() || position - merged.get(merged.size() - 1) > 1.2D) {
                merged.add(position);
            }
        }
        List<Series> series = new ArrayList<>();
        for (double position : merged) {
            double[] center = centers.get(position);
            series.add(new Series(false, position, 3,
                    center == null ? Double.NaN : center[0],
                    center == null ? Double.NaN : center[1]));
        }
        if (merged.size() >= 2 && railY != Integer.MIN_VALUE) {
            scanPlatforms(level, world, originX, originZ, axisX, axisZ, railY, merged, series);
        }
        series.sort(Comparator.comparingDouble(Series::position));
        return series;
    }

    /**
     * Finds continuous non-track blocks at rail height between the outermost
     * tracks. The spreadsheet calls those platforms and numbers them with
     * Arabic numerals.
     */
    private void scanPlatforms(Level level, World world, double originX, double originZ,
                               double axisX, double axisZ, int railY, List<Double> tracks,
                               List<Series> out) {
        double first = tracks.get(0);
        double last = tracks.get(tracks.size() - 1);
        int runStart = Integer.MIN_VALUE;
        int runEnd = Integer.MIN_VALUE;
        for (int step = (int) Math.ceil(first); step <= (int) Math.floor(last); step++) {
            int x = (int) Math.floor(originX + axisX * step);
            int z = (int) Math.floor(originZ + axisZ * step);
            boolean hit = false;
            try {
                if (world.getBlockEntity(new Vec3i(x, railY, z), TileRailBase.class) == null) {
                    BlockPos pos = new BlockPos(x, railY, z);
                    BlockState state = level.getBlockState(pos);
                    BlockState above = level.getBlockState(pos.above());
                    boolean solid = !state.isAir() && state.canOcclude();
                    boolean open = above.isAir() || !above.canOcclude();
                    boolean supported = level.getBlockState(pos.below()).canOcclude();
                    hit = solid && open && supported;
                }
            } catch (RuntimeException ignored) {
                hit = false;
            }
            if (hit) {
                if (runStart == Integer.MIN_VALUE) {
                    runStart = step;
                }
                runEnd = step;
            } else if (runStart != Integer.MIN_VALUE) {
                addPlatform(out, runStart, runEnd);
                runStart = Integer.MIN_VALUE;
            }
        }
        if (runStart != Integer.MIN_VALUE) {
            addPlatform(out, runStart, runEnd);
        }
    }

    private static void addPlatform(List<Series> out, int start, int end) {
        int width = end - start + 1;
        // Only continuous runs longer than one block count; an over-wide run is
        // terrain rather than a built platform.
        if (width < 2 || width > 24) {
            return;
        }
        out.add(new Series(true, (start + end) * 0.5D, width, Double.NaN, Double.NaN));
    }

    private static TileRail resolve(TileRailBase tile) {
        if (tile instanceof TileRail rail && rail.info != null) {
            return rail;
        }
        return tile.getParentTile();
    }

    private static BlockPos markerOf(TileRail rail) {
        Vec3i pos = rail.getPos();
        Vec3i parent = rail.getParent();
        return (parent != null ? parent : pos).internal();
    }

    private boolean advancedVisible() {
        return this.advanced;
    }

    private int visibleRows() {
        return advancedVisible() ? TOTAL_ROWS : ADVANCED_ROW + 1;
    }

    private int tableHeight() {
        return HEADER_HEIGHT + visibleRows() * ROW_HEIGHT;
    }

    private int trackCount() {
        return Math.max(1, this.tracks.size());
    }

    @Override
    protected void init() {
        this.top = (this.height - tableHeight()) / 2;
        this.left = (this.width - TABLE_WIDTH) / 2;
        int cx = this.left + COLS[3];
        int headerY = this.top + TITLE_HEIGHT + HEADER_ROW;

        this.upperBox = numberBox(cx + BOX_X, headerY + 1, BOX_WIDTH, format1(this.upper), 5,
                text -> {
                    if (this.syncingBoxes) {
                        return;
                    }
                    this.upper = parseFloat(text, this.upper);
                    clamp();
                    this.lower = Math.max(0.5F, this.upper - ROPE_GAP);
                    setBoxSilently(this.lowerBox, format1(this.lower));
                    sendSpan();
                });
        this.lowerBox = numberBox(cx + BOX_X, headerY + HEADER_ROW + 1, BOX_WIDTH,
                format1(this.lower), 5, text -> {
                    if (this.syncingBoxes) {
                        return;
                    }
                    this.lower = parseFloat(text, this.lower);
                    clamp();
                    this.upper = Math.min(30.0F, this.lower + ROPE_GAP);
                    setBoxSilently(this.upperBox, format1(this.upper));
                    sendSpan();
                });
        this.shortestBox = numberBox(cx + BOX_X, headerY + HEADER_ROW * 2 + 1, BOX_WIDTH,
                format1(this.shortest), 5, text -> {
                    this.shortest = parseFloat(text, this.shortest);
                    sendSpan();
                });
        this.moreBox = numberBox(cx + BOX_X, headerY + HEADER_ROW * 3 + 1, BOX_WIDTH,
                Integer.toString(this.more), 3, text -> {
                    this.more = parseInt(text, this.more);
                    sendSpan();
                });

        stepButton(cx, 1, "-", () -> {
            this.upper -= 0.1F;
            this.lower = this.upper - ROPE_GAP;
        });
        stepButton(cx, 1, "+", () -> {
            this.upper += 0.1F;
            this.lower = this.upper - ROPE_GAP;
        });
        stepButton(cx, 2, "-", () -> {
            this.lower -= 0.1F;
            this.upper = this.lower + ROPE_GAP;
        });
        stepButton(cx, 2, "+", () -> {
            this.lower += 0.1F;
            this.upper = this.lower + ROPE_GAP;
        });
        stepButton(cx, 3, "-", () -> this.shortest -= 0.1F);
        stepButton(cx, 3, "+", () -> this.shortest += 0.1F);
        stepButton(cx, 4, "-", () -> this.more -= 1);
        stepButton(cx, 4, "+", () -> this.more += 1);

        int cellWidth = valueCellWidth();
        int tracksTop = this.top + HEADER_HEIGHT;
        for (int i = 0; i < this.tracks.size(); i++) {
            Row row = this.tracks.get(i);
            final int trackIndex = i;
            int cellX = valueCellX(i);
            int fieldX = cellX + 3;
            int fieldWidth = Math.max(20, cellWidth - 6);
            addRenderableWidget(Button.builder(Component.literal(nodeLabel(row, fieldWidth)), button ->
                            openNodePicker(trackIndex))
                    .bounds(fieldX, tracksTop + NODE_ROW * ROW_HEIGHT + 3, fieldWidth,
                            CELL_BOX_HEIGHT)
                    .build());
            addRenderableWidget(Button.builder(directionLabel(row.reverse), button -> {
                row.reverse = !row.reverse;
                button.setMessage(directionLabel(row.reverse));
                sendSpan();
            }).bounds(fieldX, tracksTop + DIRECTION_ROW * ROW_HEIGHT + 3, fieldWidth,
                    CELL_BOX_HEIGHT).build());
            if (this.advanced) {
                numberBox(fieldX, tracksTop + ADVANCED_ROW * ROW_HEIGHT + 3, fieldWidth,
                        Integer.toString(row.blocks), 3, text -> {
                            row.blocks = parseInt(text, row.blocks);
                            sendSpan();
                        });
                numberBox(fieldX, tracksTop + PULL_ROW * ROW_HEIGHT + 3,
                        fieldWidth, Integer.toString(row.pull), 5, text -> {
                            row.pull = parseInt(text, row.pull);
                            sendSpan();
                        });
                numberBox(fieldX, tracksTop + CONTACT_ROW * ROW_HEIGHT + 3,
                        fieldWidth, format1(row.contactHeight), 5, text -> {
                            row.contactHeight = parseFloat(text, row.contactHeight);
                            sendSpan();
                        });
            }
        }
    }

    /** Display name of the reserved node type chosen for one track, fitted to the cell. */
    private String nodeLabel(Row row, int maxWidth) {
        FrameType type = FrameTypeRegistry.byId(FrameTypeRegistry.Kind.NODE, row.nodeType);
        if (type == null) {
            return "-";
        }
        return this.font.plainSubstrByWidth(type.displayName(), Math.max(8, maxWidth - 6));
    }

    private void openColumnPicker(boolean right) {
        String current = right ? this.rightTypeId : this.leftTypeId;
        Minecraft.getInstance().setScreen(new FrameTypePickerScreen(this,
                FrameTypeRegistry.Kind.COLUMN, current, id -> {
                    if (right) {
                        this.rightTypeId = id;
                    } else {
                        this.leftTypeId = id;
                    }
                    sendSpan();
                }));
    }

    private void openNodePicker(int trackIndex) {
        if (trackIndex < 0 || trackIndex >= this.tracks.size()) {
            return;
        }
        Row row = this.tracks.get(trackIndex);
        Minecraft.getInstance().setScreen(new FrameTypePickerScreen(this,
                FrameTypeRegistry.Kind.NODE, row.nodeType, id -> {
                    row.nodeType = id;
                    sendSpan();
                }));
    }

    private EditBox numberBox(int x, int y, int width, String value, int maxLength,
                              Consumer<String> responder) {
        EditBox box = new EditBox(this.font, x, y, width, CELL_BOX_HEIGHT, Component.empty());
        box.setMaxLength(maxLength);
        box.setValue(value);
        box.setResponder(responder);
        addRenderableWidget(box);
        return box;
    }

    private void stepButton(int cx, int row, String label, Runnable action) {
        boolean plus = "+".equals(label);
        int x = cx + (plus ? PLUS_X : MINUS_X);
        int y = this.top + TITLE_HEIGHT + row * HEADER_ROW + 1;
        addRenderableWidget(Button.builder(Component.literal(label), button -> {
            action.run();
            clamp();
            syncHeaderBoxes();
            sendSpan();
        }).bounds(x, y, BUTTON_SIZE, BUTTON_SIZE).build());
    }

    private void syncHeaderBoxes() {
        this.syncingBoxes = true;
        try {
            if (this.upperBox != null) {
                this.upperBox.setValue(format1(this.upper));
            }
            if (this.lowerBox != null) {
                this.lowerBox.setValue(format1(this.lower));
            }
            if (this.shortestBox != null) {
                this.shortestBox.setValue(format1(this.shortest));
            }
            if (this.moreBox != null) {
                this.moreBox.setValue(Integer.toString(this.more));
            }
        } finally {
            this.syncingBoxes = false;
        }
    }

    /** Writes a partner field without re-entering its responder. */
    private void setBoxSilently(EditBox box, String value) {
        if (box == null) {
            return;
        }
        this.syncingBoxes = true;
        try {
            box.setValue(value);
        } finally {
            this.syncingBoxes = false;
        }
    }

    private void clamp() {
        this.upper = Math.max(0.5F, Math.min(30.0F, round1(this.upper)));
        this.lower = Math.max(0.5F, Math.min(30.0F, round1(this.lower)));
        this.shortest = Math.max(0.1F, Math.min(10.0F, round1(this.shortest)));
        this.more = Math.max(1, Math.min(99, this.more));
    }

    private static float round1(float value) {
        return Math.round(value * 10.0F) / 10.0F;
    }

    private static String format1(float value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static float parseFloat(String text, float fallback) {
        try {
            return Float.parseFloat(text.trim());
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static Component directionLabel(boolean reverse) {
        return Component.translatable(reverse
                ? "gui.irelectricage.frame.table.reverse"
                : "gui.irelectricage.frame.table.forward");
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        int cx = this.left + COLS[3];
        int y = this.top + TITLE_HEIGHT + 3;
        // Length is measured from the two poles, so it is read-only.
        centered(graphics, String.format(Locale.ROOT, "%.1f", this.spanLength),
                cx + (BOX_X + PLUS_X) / 2, y + 3, TEXT);
        drawColumnPreview(graphics, this.leftTypeId, COLS[2], COLS[3] - COLS[2]);
        drawColumnPreview(graphics, this.rightTypeId, COLS[4], COLS[5] - COLS[4]);
    }

    /** The type cells show the selected column model, without any number text. */
    private void drawColumnPreview(GuiGraphics graphics, String id, int columnX, int columnWidth) {
        FrameType type = FrameTypeRegistry.byId(FrameTypeRegistry.Kind.COLUMN, id);
        if (type == null) {
            return;
        }
        float centerX = this.left + columnX + columnWidth / 2.0F;
        float centerY = this.top + TITLE_HEIGHT + (HEADER_HEIGHT - TITLE_HEIGHT) / 2.0F;
        ObjModelRenderer.render(graphics, type.model(), centerX, centerY, 62.0F, 13.0F, 1.0F);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        drawHeader(graphics);
        drawTracks(graphics);
        graphics.drawString(this.font,
                Component.translatable("gui.irelectricage.frame.table.hint"),
                this.left, this.top + tableHeight() + 6, 0xA0A0A0, false);
    }

    private void drawHeader(GuiGraphics graphics) {
        int x0 = this.left;
        int y = this.top;
        cell(graphics, x0 + COLS[0], y, COLS[1] - COLS[0], HEADER_HEIGHT, BLUE);
        cell(graphics, x0 + COLS[1], y, COLS[2] - COLS[1], HEADER_HEIGHT, BLUE);
        cell(graphics, x0 + COLS[2], y, COLS[3] - COLS[2], HEADER_HEIGHT, BLUE);
        cell(graphics, x0 + COLS[3], y, COLS[4] - COLS[3], HEADER_HEIGHT, GREEN);
        cell(graphics, x0 + COLS[4], y, COLS[5] - COLS[4], HEADER_HEIGHT, BLUE);
        cell(graphics, x0 + COLS[5], y, COLS[6] - COLS[5], HEADER_HEIGHT, BLUE);
        cell(graphics, x0 + COLS[6], y, COLS[7] - COLS[6], HEADER_HEIGHT, BLUE);

        int centerY = y + TITLE_HEIGHT + (HEADER_HEIGHT - TITLE_HEIGHT) / 2 - 4;
        centered(graphics, Component.translatable("gui.irelectricage.frame.table.left"),
                x0 + (COLS[0] + COLS[1]) / 2, centerY, TEXT);
        centered(graphics, Component.translatable("gui.irelectricage.frame.table.type"),
                x0 + (COLS[1] + COLS[2]) / 2, centerY, TEXT);
        centered(graphics, Component.translatable("gui.irelectricage.frame.table.title"),
                x0 + (COLS[3] + COLS[4]) / 2, y + 5, TEXT);
        centered(graphics, Component.translatable("gui.irelectricage.frame.table.type"),
                x0 + (COLS[5] + COLS[6]) / 2, centerY, TEXT);
        centered(graphics, Component.translatable("gui.irelectricage.frame.table.right"),
                x0 + (COLS[6] + COLS[7]) / 2, centerY, TEXT);

        int cx = x0 + COLS[3];
        headerRow(graphics, cx, y + TITLE_HEIGHT + HEADER_ROW * 0,
                "gui.irelectricage.frame.table.length");
        headerRow(graphics, cx, y + TITLE_HEIGHT + HEADER_ROW * 1,
                "gui.irelectricage.frame.table.upper");
        headerRow(graphics, cx, y + TITLE_HEIGHT + HEADER_ROW * 2,
                "gui.irelectricage.frame.table.lower");
        headerRow(graphics, cx, y + TITLE_HEIGHT + HEADER_ROW * 3,
                "gui.irelectricage.frame.table.shortest");
        headerRow(graphics, cx, y + TITLE_HEIGHT + HEADER_ROW * 4,
                "gui.irelectricage.frame.table.more");
        grid(graphics);
    }

    private void headerRow(GuiGraphics graphics, int x, int y, String key) {
        graphics.drawString(this.font, Component.translatable(key),
                x + LABEL_X, y + 4, TEXT, false);
    }

    private void drawTracks(GuiGraphics graphics) {
        int y = this.top + HEADER_HEIGHT;
        int labelWidth = COLS[2];
        String[] keys = {
                "gui.irelectricage.frame.table.track",
                "gui.irelectricage.frame.table.node",
                "gui.irelectricage.frame.table.pull_dir",
                "gui.irelectricage.frame.table.advanced",
                "gui.irelectricage.frame.table.pull",
                "gui.irelectricage.frame.table.contact",
                "gui.irelectricage.frame.table.platform",
                "gui.irelectricage.frame.table.non_electric"
        };
        int rows = visibleRows();
        int cellWidth = valueCellWidth();
        int count = trackCount();
        for (int row = 0; row < rows; row++) {
            int rowY = y + row * ROW_HEIGHT;
            cell(graphics, this.left, rowY, labelWidth, ROW_HEIGHT, YELLOW);
            if (row == ADVANCED_ROW) {
                drawCheckbox(graphics, this.left + 9, rowY + 5, this.advanced);
                graphics.drawString(this.font, Component.translatable(keys[row]),
                        this.left + 19, rowY + 6, RED, false);
            } else {
                graphics.drawString(this.font, Component.translatable(keys[row]),
                        this.left + 4, rowY + 6, TEXT, false);
            }
            for (int i = 0; i < count; i++) {
                int cellX = valueCellX(i);
                cell(graphics, cellX, rowY, cellWidth, ROW_HEIGHT, WHITE);
                Row track = i < this.tracks.size() ? this.tracks.get(i) : null;
                int centerX = cellX + cellWidth / 2;
                if (row == 0) {
                    centered(graphics, track != null ? track.name : "-", centerX, rowY + 6, TEXT);
                } else if (row == ADVANCED_ROW && !this.advanced) {
                    centered(graphics, "-", centerX, rowY + 6, TEXT);
                } else if (row == PLATFORM_ROW && this.advanced) {
                    drawCheckbox(graphics, centerX, rowY + 5, track != null && track.platform);
                } else if (row == NON_ELECTRIC_ROW && this.advanced) {
                    drawCheckbox(graphics, centerX, rowY + 5, track != null && track.nonElectric);
                }
                // Node, direction, spacing and pull are real widgets drawn by
                // the screen, so no text is painted for them here.
            }
        }
        grid(graphics);
    }

    private int valueCellX(int track) {
        return this.left + COLS[2] + track * valueCellWidth();
    }

    private int valueCellWidth() {
        return (COLS[7] - COLS[2]) / trackCount();
    }

    private void drawCheckbox(GuiGraphics graphics, int centerX, int y, boolean checked) {
        int x = centerX - 5;
        graphics.fill(x, y, x + 10, y + 10, 0xFFFFFFFF);
        graphics.fill(x, y, x + 10, y + 1, GRID);
        graphics.fill(x, y + 9, x + 10, y + 10, GRID);
        graphics.fill(x, y, x + 1, y + 10, GRID);
        graphics.fill(x + 9, y, x + 10, y + 10, GRID);
        if (checked) {
            graphics.fill(x + 2, y + 2, x + 8, y + 8, 0xFF2E7D32);
        }
    }

    private void cell(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + height, color);
    }

    private void centered(GuiGraphics graphics, Component text, int centerX, int y, int color) {
        graphics.drawString(this.font, text, centerX - this.font.width(text) / 2, y,
                color, false);
    }

    private void centered(GuiGraphics graphics, String text, int centerX, int y, int color) {
        graphics.drawString(this.font, text, centerX - this.font.width(text) / 2, y,
                color, false);
    }

    private static boolean inCheckbox(double mouseX, double mouseY, int centerX, int y) {
        return mouseX >= centerX - 5 && mouseX <= centerX + 5
                && mouseY >= y && mouseY <= y + 10;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            // The two tall column-type cells open the model picker.
            if (mouseY >= this.top && mouseY <= this.top + HEADER_HEIGHT) {
                if (mouseX >= this.left + COLS[2] && mouseX <= this.left + COLS[3]) {
                    openColumnPicker(false);
                    return true;
                }
                if (mouseX >= this.left + COLS[4] && mouseX <= this.left + COLS[5]) {
                    openColumnPicker(true);
                    return true;
                }
            }
            int advancedY = this.top + HEADER_HEIGHT + ADVANCED_ROW * ROW_HEIGHT + 5;
            if (inCheckbox(mouseX, mouseY, this.left + 9, advancedY)) {
                this.advanced = !this.advanced;
                this.rebuildWidgets();
                return true;
            }
            if (this.advanced) {
                int cellWidth = valueCellWidth();
                int platformY = this.top + HEADER_HEIGHT + PLATFORM_ROW * ROW_HEIGHT + 5;
                int nonElectricY = this.top + HEADER_HEIGHT + NON_ELECTRIC_ROW * ROW_HEIGHT + 5;
                for (int i = 0; i < this.tracks.size(); i++) {
                    Row row = this.tracks.get(i);
                    int centerX = valueCellX(i) + cellWidth / 2;
                    if (inCheckbox(mouseX, mouseY, centerX, platformY)) {
                        row.platform = !row.platform;
                        sendSpan();
                        return true;
                    }
                    if (inCheckbox(mouseX, mouseY, centerX, nonElectricY)) {
                        row.nonElectric = !row.nonElectric;
                        sendSpan();
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** One-pixel grid: header columns plus the track section. */
    private void grid(GuiGraphics graphics) {
        int y0 = this.top;
        int y1 = this.top + tableHeight();
        int headerBottom = y0 + HEADER_HEIGHT;
        for (int x : COLS) {
            graphics.fill(this.left + x, y0, this.left + x + 1, headerBottom, GRID);
        }
        graphics.fill(this.left, headerBottom, this.left + TABLE_WIDTH, headerBottom + 1, GRID);
        for (int row = 0; row <= visibleRows(); row++) {
            int y = headerBottom + row * ROW_HEIGHT;
            graphics.fill(this.left, y, this.left + TABLE_WIDTH, y + 1, GRID);
        }
        graphics.fill(this.left, y0, this.left + TABLE_WIDTH, y0 + 1, GRID);
        graphics.fill(this.left, y1 - 1, this.left + TABLE_WIDTH, y1, GRID);
        graphics.fill(this.left, headerBottom, this.left + 1, y1, GRID);
        graphics.fill(this.left + COLS[2], headerBottom, this.left + COLS[2] + 1, y1, GRID);
        for (int track = 0; track <= trackCount(); track++) {
            int x = this.left + COLS[2] + track * valueCellWidth();
            graphics.fill(x, headerBottom, x + 1, y1, GRID);
        }
        graphics.fill(this.left + TABLE_WIDTH - 1, headerBottom,
                this.left + TABLE_WIDTH, y1, GRID);
    }

    @Override
    public void onClose() {
        sendSpan();
        super.onClose();
    }

    /** Pushes the whole table to the server so the world preview stays live. */
    private void sendSpan() {
        clamp();
        List<FrameTrackData> data = new ArrayList<>(this.tracks.size());
        int electrified = 0;
        for (Row row : this.tracks) {
            if (!row.nonElectric) {
                electrified++;
            }
            data.add(new FrameTrackData(row.name, row.nodeType, row.reverse, row.blocks,
                    row.pull, row.contactHeight, row.offset, row.platform, row.nonElectric,
                    row.trackX, row.trackZ));
        }
        PacketDistributor.sendToServer(new FrameSpanPayload(this.leftColumn, this.upper,
                this.lower, this.shortest, this.more, electrified, data,
                this.leftTypeId, this.rightTypeId));
        // The renderer prefers this client-side copy, so the world always
        // matches the table even if the block-entity sync is delayed.
        FrameNodeRenderer.setPreview(this.leftColumn, data);
        // Mirror the change on the local block entity so the world preview
        // updates immediately even before the server sync arrives.
        if (Minecraft.getInstance().level != null
                && Minecraft.getInstance().level.getBlockEntity(this.leftColumn)
                instanceof FramePoleBlockEntity be) {
            be.configureSpan(this.upper, this.lower, this.shortest, this.more, electrified,
                    data, this.leftTypeId, this.rightTypeId);
            // Both columns feed the rope drawing, so refresh the mate too.
            if (be.mate() != null && Minecraft.getInstance().level
                    .getBlockEntity(be.mate()) instanceof FramePoleBlockEntity mate) {
                mate.configureSpan(this.upper, this.lower, this.shortest, this.more,
                        electrified, data, this.leftTypeId, this.rightTypeId);
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** One detected table column: a track or a platform. */
    private record Series(boolean platform, double position, int width,
                          double trackX, double trackZ) {
    }

    /** Editable state of one table column. */
    private static final class Row {
        final String name;
        String nodeType;
        boolean reverse;
        int blocks;
        int pull;
        float contactHeight;
        double offset;
        boolean platform;
        boolean nonElectric;
        double trackX = FrameTrackData.UNKNOWN_CENTER;
        double trackZ = FrameTrackData.UNKNOWN_CENTER;

        Row(String name) {
            this.name = name;
            this.nodeType = "";
            this.blocks = FrameTrackData.DEFAULT_BLOCKS;
            this.pull = FrameTrackData.DEFAULT_PULL;
            this.contactHeight = FrameTrackData.DEFAULT_CONTACT_HEIGHT;
            this.offset = FrameTrackData.UNKNOWN_OFFSET;
        }

        Row(FrameTrackData data) {
            this.name = data.name();
            this.nodeType = data.nodeType() == null ? "" : data.nodeType();
            this.reverse = data.reverse();
            this.blocks = data.blocks();
            this.pull = data.pull();
            this.contactHeight = data.contactHeight() == FrameTrackData.LEGACY_CONTACT_HEIGHT
                    ? FrameTrackData.DEFAULT_CONTACT_HEIGHT : data.contactHeight();
            this.offset = data.offset();
            this.platform = data.platform();
            this.nonElectric = data.nonElectric();
            this.trackX = data.trackX();
            this.trackZ = data.trackZ();
        }
    }
}
