package com.xoao.electricage.support;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.xoao.electricage.frame.FrameNodes;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

/**
 * Picks a contact-wire span under the crosshair and installs a jumper clamp on it.
 *
 * <p>A span is one stored pole link ({@code pole.links()}); the clamp keeps its
 * position as a fraction along that span. Its {@code inN} terminal is matched to
 * a switch {@code outN} with exactly the same number, so {@code out11} only
 * accepts {@code in11}. The player can also right-click a switch first to pin
 * the exact terminal, and shift-right-click a clamp to remove it.</p>
 */
public final class JumperPlacement {
    /** How close the look ray has to pass the contact wire, in blocks. */
    private static final double PICK_RADIUS = 0.45D;
    /** Look-ray distance for switch terminals and installed clamps. */
    private static final double TERMINAL_RADIUS = 1.6D;
    private static final double LINE_RADIUS = 0.3D;
    /** Blocks around the player scanned for span endpoints and switches. */
    private static final int SCAN_RADIUS = 64;
    /** Switches farther than this from the clamp are ignored. */
    private static final int SWITCH_RADIUS = 64;

    private JumperPlacement() {
    }

    /** A span under the crosshair plus the fraction along its contact wire. */
    public record Target(SupportPoleBlockEntity owner, WirePort local, WirePort remote,
                         BlockPos other, String track, String group, String localGroup,
                         float t, double along) {
    }

    /** One switch terminal under the crosshair. */
    public record SwitchTarget(BlockPos pos, String group, Vec3 point, double along) {
    }

    /** One installed clamp under the crosshair. */
    public record Installed(SupportPoleBlockEntity owner, SupportPoleBlockEntity.GridLink grid,
                            double along) {
    }

    /** Result of an install attempt. */
    public enum Result {
        INSTALLED,
        REMOVED,
        NO_MATCH,
        FAILED
    }

    private record OutCandidate(BlockPos pos, String group, String digits, Vec3 point) {
    }

    private record Desired(String inGroup, BlockPos switchPos, String outGroup) {
    }

    private record SpanGeometry(Vec3 from, Vec3 to, Vec3 fromMessenger, Vec3 toMessenger) {
    }

    private record GridGeometry(Vec3 contact, Vec3 messenger, Vec3 from, Vec3 to,
                                Vec3 inPoint, Vec3 outPoint, List<Vec3[]> droppers) {
    }

    /** Nearest span under the look ray, or {@code null}. */
    public static Target pick(Level level, Player player, double reach) {
        if (level == null || player == null) {
            return null;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        List<SupportPoleBlockEntity> poles = polesNear(level, eye, SCAN_RADIUS);
        Map<BlockPos, SupportPoleBlockEntity> byPos = new HashMap<>();
        for (SupportPoleBlockEntity pole : poles) {
            byPos.put(pole.getBlockPos(), pole);
        }
        Target best = null;
        double bestAlong = reach;
        double bestDistance = PICK_RADIUS;
        for (SupportPoleBlockEntity pole : poles) {
            for (SupportPoleBlockEntity.Link link : pole.links()) {
                // 跳线网格挂在接触线上：承力索跨距不参与拾取。
                if (!link.local().isContact() || isMessenger(link.localGroup())) {
                    continue;
                }
                Vec3 from = WireLinks.point(pole, link.local(), link.localGroup());
                Vec3 to;
                if (link.track().isEmpty()) {
                    if (!link.remote().isContact() || isMessenger(link.group())) {
                        continue;
                    }
                    if (!canonical(pole.getBlockPos(), link.pos(), link.local(), link.remote())) {
                        continue;
                    }
                    SupportPoleBlockEntity other = byPos.get(link.pos());
                    if (other == null) {
                        continue;
                    }
                    to = WireLinks.point(other, link.remote(), link.group());
                } else {
                    if (isMessenger(link.group())) {
                        continue;
                    }
                    to = FrameNodes.point(level, link.pos(), link.track(), link.group());
                }
                if (from == null || to == null) {
                    continue;
                }
                double[] hit = closestOnSegment(eye, look, from, to);
                if (hit == null) {
                    continue;
                }
                double along = hit[0];
                if (along < 0.3D || along > bestAlong) {
                    continue;
                }
                Vec3 point = from.add(to.subtract(from).scale(hit[1]));
                double distance = eye.add(look.scale(along)).distanceTo(point);
                if (distance > PICK_RADIUS) {
                    continue;
                }
                if (along < bestAlong || (along == bestAlong && distance < bestDistance)) {
                    bestAlong = along;
                    bestDistance = distance;
                    best = new Target(pole, link.local(), link.remote(), link.pos(), link.track(),
                            link.group(), link.localGroup(), (float) hit[1], along);
                }
            }
        }
        return best;
    }

    /** Nearest exposed switch {@code outN} under the look ray, or {@code null}. */
    public static SwitchTarget pickSwitch(Level level, Player player, double reach) {
        if (level == null || player == null) {
            return null;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        SwitchTarget best = null;
        double bestAlong = reach;
        for (SupportPoleBlockEntity pole : polesNear(level, eye, SWITCH_RADIUS)) {
            if (pole.switchId().isEmpty()) {
                continue;
            }
            for (Map.Entry<String, Vec3> entry : SupportNodes.switchOuts(pole).entrySet()) {
                Vec3 point = entry.getValue();
                Vec3 offset = point.subtract(eye);
                double along = offset.dot(look);
                if (along < 0.3D || along > bestAlong) {
                    continue;
                }
                if (offset.subtract(look.scale(along)).length() > TERMINAL_RADIUS) {
                    continue;
                }
                bestAlong = along;
                best = new SwitchTarget(pole.getBlockPos(), entry.getKey(), point, along);
            }
        }
        return best;
    }

    /**
     * Pins one switch terminal on the tool. Prefers a terminal whose number
     * matches the grid model currently saved on the tool.
     */
    public static boolean selectSwitch(Player player, ItemStack stack, SupportPoleBlockEntity pole) {
        if (player == null || stack == null || pole == null || pole.switchId().isEmpty()) {
            return false;
        }
        Map<String, Vec3> outs = SupportNodes.switchOuts(pole);
        if (outs.isEmpty()) {
            return false;
        }
        Set<String> wanted = new HashSet<>();
        AddonSelection selection = AddonSelection.read(stack);
        SupportType type = selection == null ? null : SupportRegistry.get(selection.id());
        if (type != null && type.category() == SupportCategory.GRID) {
            for (String in : JumperGrid.inGroups(type.model())) {
                String digits = JumperGrid.digits(in, "in");
                if (digits != null) {
                    wanted.add(digits);
                }
            }
        }
        Vec3 eye = player.getEyePosition();
        String bestGroup = null;
        double bestDistance = Double.MAX_VALUE;
        for (Map.Entry<String, Vec3> entry : outs.entrySet()) {
            String digits = JumperGrid.digits(entry.getKey(), "out");
            if (!wanted.isEmpty() && (digits == null
                    || wanted.stream().noneMatch(in -> sameSpec(in, digits)))) {
                continue;
            }
            double distance = entry.getValue().distanceToSqr(eye);
            if (distance < bestDistance) {
                bestDistance = distance;
                bestGroup = entry.getKey();
            }
        }
        if (bestGroup == null) {
            bestGroup = outs.keySet().iterator().next();
        }
        JumperTarget target = new JumperTarget(pole.getBlockPos(), bestGroup);
        if (target.equals(JumperTarget.read(stack))) {
            JumperTarget.clear(stack);
            message(player, "已取消选择开关端子。");
            return true;
        }
        JumperTarget.write(stack, target);
        player.displayClientMessage(Component.literal("已选择开关 " + bestGroup + " @ ("
                + pole.getBlockPos().getX() + ", " + pole.getBlockPos().getY() + ", "
                + pole.getBlockPos().getZ() + ")，再右击接触线安装跳线。"), true);
        return true;
    }

    /** Pins one exact terminal that the crosshair is aiming at. */
    public static void selectTerminal(Player player, ItemStack stack, SwitchTarget target) {
        if (player == null || stack == null || target == null) {
            return;
        }
        JumperTarget next = new JumperTarget(target.pos(), target.group());
        if (next.equals(JumperTarget.read(stack))) {
            JumperTarget.clear(stack);
            message(player, "已取消选择开关端子。");
            return;
        }
        JumperTarget.write(stack, next);
        message(player, "已选择开关 " + target.group() + " @ (" + target.pos().getX() + ", "
                + target.pos().getY() + ", " + target.pos().getZ() + ")，再右击接触线安装跳线。");
    }

    /**
     * Installs {@code modelId} on the picked span and ties its input terminal to
     * {@code forced} when given, otherwise to the closest matching switch output.
     */
    public static Result install(Level level, Player player, Target target, String modelId,
                                 boolean mirror, JumperTarget forced) {
        if (level == null || target == null || target.owner() == null || target.owner().isRemoved()) {
            return Result.FAILED;
        }
        SupportType type = SupportRegistry.get(modelId);
        if (type == null || type.category() != SupportCategory.GRID) {
            return Result.FAILED;
        }
        SupportPoleBlockEntity owner = target.owner();
        SpanGeometry span = span(level, owner, target);
        if (span == null) {
            return Result.FAILED;
        }
        Vec3 from = span.from();
        Vec3 to = span.to();
        float t = Math.max(0.0F, Math.min(1.0F, target.t()));
        Vec3 contact = from.add(to.subtract(from).scale(t));
        Vec3 messenger = JumperGrid.messengerPoint(span.fromMessenger(), span.toMessenger(),
                from, to, t);

        String model = type.model();
        double scale = type.scale() * owner.gaugeScale(target.local().side());
        double yaw = Math.atan2(-(to.z - from.z), to.x - from.x);
        if (mirror) {
            yaw += Math.PI;
        }
        Vec3 cableAnchor = JumperGrid.cableAnchor(model);
        List<OutCandidate> outs = switchOuts(level, contact);
        // 一个 out 只能接一个 in：排除其他跳线已经占用的端子。
        Set<String> used = usedOuts(level, contact, target, type.id(), t, mirror);
        List<String> ins = JumperGrid.inGroups(model);
        if (ins.isEmpty()) {
            message(player, "该网格没有 in 端子，无法连接开关。");
            return Result.NO_MATCH;
        }

        List<Desired> desired = new ArrayList<>();
        if (forced != null && !forced.outGroup().isEmpty()) {
            OutCandidate pinned = null;
            for (OutCandidate out : outs) {
                if (out.pos().equals(forced.switchPos()) && out.group().equals(forced.outGroup())) {
                    pinned = out;
                    break;
                }
            }
            if (pinned == null) {
                message(player, "选中的开关端子已不存在，请重新右击开关选择。");
                return Result.FAILED;
            }
            if (used.contains(outKey(pinned.pos(), pinned.group()))) {
                message(player, "开关 " + pinned.group() + " 已被其他跳线占用。");
                return Result.NO_MATCH;
            }
            String chosenIn = null;
            for (String in : ins) {
                if (pinned.digits() != null && sameSpec(pinned.digits(), JumperGrid.digits(in, "in"))) {
                    chosenIn = in;
                    break;
                }
            }
            if (chosenIn == null) {
                message(player, "开关 " + pinned.group() + " 与网格的 in 编号不匹配，未安装。");
                return Result.NO_MATCH;
            }
            desired.add(new Desired(chosenIn, pinned.pos(), pinned.group()));
        } else {
            for (String in : ins) {
                String inDigits = JumperGrid.digits(in, "in");
                if (inDigits == null) {
                    message(player, "网格 " + in + " 没有数字编号，未安装。");
                    return Result.NO_MATCH;
                }
                Vec3 inPoint = modelPoint(messenger, cableAnchor,
                        JumperGrid.groupCenter(model, in), scale, yaw);
                if (inPoint == null) {
                    message(player, "网格 " + in + " 没有有效的接线点，未安装。");
                    return Result.NO_MATCH;
                }
                OutCandidate best = null;
                double bestDistance = Double.MAX_VALUE;
                for (OutCandidate out : outs) {
                    if (!sameSpec(inDigits, out.digits())
                            || used.contains(outKey(out.pos(), out.group()))) {
                        continue;
                    }
                    double distance = inPoint.distanceToSqr(out.point());
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = out;
                    }
                }
                if (best == null) {
                    message(player, "网格 " + in + " 找不到空闲的匹配开关端子，未安装。");
                    return Result.NO_MATCH;
                }
                used.add(outKey(best.pos(), best.group()));
                desired.add(new Desired(in, best.pos(), best.group()));
            }
        }
        if (desired.isEmpty()) {
            message(player, "该网格没有可连接的 in 端子。");
            return Result.NO_MATCH;
        }

        // 同一位置再次右击同样的接线则取消（两个相同位置 = 先选开关，再点同一条线）。
        boolean allExist = true;
        for (Desired connection : desired) {
            if (!hasLink(owner, target, type.id(), t, mirror, connection)) {
                allExist = false;
                break;
            }
        }
        if (allExist) {
            int removed = owner.removeGridsAt(target.other(), target.track(), target.group(),
                    target.local(), target.localGroup(), type.id(), t, mirror);
            if (removed > 0) {
                message(player, "已移除跳线网格。");
                return Result.REMOVED;
            }
        }

        StringBuilder links = new StringBuilder();
        for (Desired connection : desired) {
            owner.putGrid(new SupportPoleBlockEntity.GridLink(target.local(), target.remote(),
                    target.other(), target.track(), target.group(), target.localGroup(),
                    type.id(), t, connection.inGroup(), connection.switchPos(),
                    connection.outGroup(), mirror));
            if (links.length() > 0) {
                links.append(", ");
            }
            links.append(connection.inGroup()).append("→").append(connection.outGroup());
        }
        message(player, "跳线网格已安装：" + links);
        return Result.INSTALLED;
    }

    private static String outKey(BlockPos pos, String group) {
        return pos.asLong() + ":" + group;
    }

    /** 其他跳线已经占用的 out 端子；同一个网格自己的旧连接允许复用。 */
    private static Set<String> usedOuts(Level level, Vec3 around, Target target, String modelId,
                                        float t, boolean mirror) {
        Set<String> used = new HashSet<>();
        for (SupportPoleBlockEntity pole : polesNear(level, around, SWITCH_RADIUS)) {
            for (SupportPoleBlockEntity.GridLink grid : pole.grids()) {
                if (grid.outGroup().isEmpty() || grid.switchPos().equals(BlockPos.ZERO)
                        || sameClamp(grid, target, modelId, t, mirror)) {
                    continue;
                }
                used.add(outKey(grid.switchPos(), grid.outGroup()));
            }
        }
        return used;
    }

    private static boolean sameClamp(SupportPoleBlockEntity.GridLink grid, Target target,
                                     String modelId, float t, boolean mirror) {
        return grid.modelId().equals(modelId) && grid.other().equals(target.other())
                && grid.track().equals(target.track()) && grid.group().equals(target.group())
                && grid.local() == target.local()
                && grid.localGroup().equals(target.localGroup())
                && grid.mirror() == mirror && Math.abs(grid.t() - t) <= 0.01F;
    }

    /**
     * 端子规格：单位数之间可以互接（out1 可接任意 in 单位数），
     * 两位数是成对的（out11↔in11、out12↔in12），单位数与两位数不能混接。
     */
    private static boolean sameSpec(String inDigits, String outDigits) {
        if (inDigits == null || outDigits == null || inDigits.length() != outDigits.length()) {
            return false;
        }
        return inDigits.length() <= 1 || inDigits.equals(outDigits);
    }

    private static boolean hasLink(SupportPoleBlockEntity owner, Target target, String modelId,
                                   float t, boolean mirror, Desired connection) {
        for (SupportPoleBlockEntity.GridLink grid : owner.grids()) {
            if (grid.other().equals(target.other()) && grid.track().equals(target.track())
                    && grid.group().equals(target.group()) && grid.local() == target.local()
                    && grid.localGroup().equals(target.localGroup())
                    && grid.modelId().equals(modelId) && grid.mirror() == mirror
                    && Math.abs(grid.t() - t) <= 0.01F
                    && grid.inGroup().equals(connection.inGroup())
                    && grid.switchPos().equals(connection.switchPos())
                    && grid.outGroup().equals(connection.outGroup())) {
                return true;
            }
        }
        return false;
    }

    /** Installed clamp under the look ray, including its dropper and jumper lines. */
    public static Installed pickInstalled(Level level, Player player, double reach) {
        if (level == null || player == null) {
            return null;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Installed best = null;
        double bestAlong = reach;
        for (SupportPoleBlockEntity pole : polesNear(level, eye, SCAN_RADIUS)) {
            for (SupportPoleBlockEntity.GridLink grid : pole.grids()) {
                GridGeometry geometry = geometry(level, pole, grid);
                if (geometry == null) {
                    continue;
                }
                double along = hitLines(eye, look, geometry);
                if (along < 0.3D || along > bestAlong) {
                    continue;
                }
                bestAlong = along;
                best = new Installed(pole, grid, along);
            }
        }
        return best;
    }

    /** Removes the clamp under the crosshair. */
    public static boolean remove(Level level, Player player, Installed installed) {
        if (installed == null || installed.owner() == null) {
            return false;
        }
        SupportPoleBlockEntity.GridLink grid = installed.grid();
        int removed = installed.owner().removeGridsAt(grid.other(), grid.track(), grid.group(),
                grid.local(), grid.localGroup(), grid.modelId(), grid.t(), grid.mirror());
        if (removed > 0) {
            message(player, "已移除跳线网格。");
            return true;
        }
        return false;
    }

    /** Removes the clamp nearest to the clicked point on one span. */
    public static boolean removeNearestOnSpan(Level level, Player player, Target target) {
        if (target == null || target.owner() == null) {
            return false;
        }
        SupportPoleBlockEntity.GridLink nearest = null;
        double best = Double.MAX_VALUE;
        for (SupportPoleBlockEntity.GridLink grid : target.owner().grids()) {
            if (!grid.other().equals(target.other()) || !grid.track().equals(target.track())
                    || !grid.group().equals(target.group())
                    || !grid.localGroup().equals(target.localGroup())
                    || grid.local() != target.local()) {
                continue;
            }
            double distance = Math.abs(grid.t() - target.t());
            if (distance < best) {
                best = distance;
                nearest = grid;
            }
        }
        if (nearest == null) {
            message(player, "这段接触网上没有跳线网格。");
            return false;
        }
        int removed = target.owner().removeGridsAt(nearest.other(), nearest.track(),
                nearest.group(), nearest.local(), nearest.localGroup(), nearest.modelId(),
                nearest.t(), nearest.mirror());
        if (removed > 0) {
            message(player, "已移除跳线网格。");
            return true;
        }
        return false;
    }

    private static GridGeometry geometry(Level level, SupportPoleBlockEntity owner,
                                         SupportPoleBlockEntity.GridLink grid) {
        SupportType type = SupportRegistry.get(grid.modelId());
        if (type == null || type.category() != SupportCategory.GRID) {
            return null;
        }
        Target target = new Target(owner, grid.local(), grid.remote(), grid.other(), grid.track(),
                grid.group(), grid.localGroup(), grid.t(), 0.0D);
        SpanGeometry span = span(level, owner, target);
        if (span == null) {
            return null;
        }
        float t = Math.max(0.0F, Math.min(1.0F, grid.t()));
        Vec3 contact = span.from().add(span.to().subtract(span.from()).scale(t));
        Vec3 messenger = JumperGrid.messengerPoint(span.fromMessenger(), span.toMessenger(),
                span.from(), span.to(), t);
        String model = type.model();
        double scale = type.scale() * owner.gaugeScale(grid.local().side());
        double yaw = Math.atan2(-(span.to().z - span.from().z), span.to().x - span.from().x);
        if (grid.mirror()) {
            yaw += Math.PI;
        }
        Vec3 poseAnchor = JumperGrid.poseAnchor(model);
        Vec3 cableAnchor = JumperGrid.cableAnchor(model);
        Vec3 inPoint = grid.inGroup().isEmpty() ? null
                : modelPoint(messenger, cableAnchor,
                        JumperGrid.groupCenter(model, grid.inGroup()), scale, yaw);
        Vec3 outPoint = null;
        SupportPoleBlockEntity switchPole = findPole(level, grid.switchPos());
        if (switchPole != null && !grid.outGroup().isEmpty()) {
            outPoint = SupportNodes.switchOut(switchPole, grid.outGroup());
        }
        List<Vec3[]> droppers = new ArrayList<>();
        for (JumperGrid.Dropper dropper : JumperGrid.droppers(model)) {
            Vec3 lower = modelPoint(contact, poseAnchor,
                    JumperGrid.groupCenter(model, dropper.poseIn()), scale, yaw);
            Vec3 upper = modelPoint(messenger, cableAnchor,
                    JumperGrid.lowestPoint(model, dropper.cableOut()), scale, yaw);
            if (lower != null && upper != null) {
                droppers.add(new Vec3[]{lower, upper});
            }
        }
        return new GridGeometry(contact, messenger, span.from(), span.to(),
                inPoint, outPoint, droppers);
    }

    private static double hitLines(Vec3 eye, Vec3 look, GridGeometry geometry) {
        double best = Double.MAX_VALUE;
        best = Math.min(best, hitSegment(eye, look, geometry.contact(), geometry.messenger()));
        if (geometry.inPoint() != null && geometry.outPoint() != null) {
            best = Math.min(best, hitSegment(eye, look, geometry.inPoint(), geometry.outPoint()));
        }
        for (Vec3[] dropper : geometry.droppers()) {
            best = Math.min(best, hitSegment(eye, look, dropper[0], dropper[1]));
        }
        Vec3 offset = geometry.contact().subtract(eye);
        double along = offset.dot(look);
        if (along > 0.3D
                && offset.subtract(look.scale(along)).length() <= PICK_RADIUS + 0.15D) {
            best = Math.min(best, along);
        }
        // 网格本体（接触线与承力索中间）也要能点中。
        Vec3 middle = geometry.contact().add(geometry.messenger()).scale(0.5D);
        Vec3 middleOffset = middle.subtract(eye);
        double middleAlong = middleOffset.dot(look);
        if (middleAlong > 0.3D
                && middleOffset.subtract(look.scale(middleAlong)).length() <= 0.5D) {
            best = Math.min(best, middleAlong);
        }
        return best;
    }

    private static double hitSegment(Vec3 eye, Vec3 look, Vec3 from, Vec3 to) {
        double[] hit = closestOnSegment(eye, look, from, to);
        if (hit == null || hit[0] < 0.3D) {
            return Double.MAX_VALUE;
        }
        Vec3 point = from.add(to.subtract(from).scale(hit[1]));
        double distance = eye.add(look.scale(hit[0])).distanceTo(point);
        return distance <= LINE_RADIUS ? hit[0] : Double.MAX_VALUE;
    }

    /** Resolves both span ends and their messenger points, or {@code null}. */
    private static SpanGeometry span(Level level, SupportPoleBlockEntity owner, Target target) {
        Vec3 from = WireLinks.point(owner, target.local(), target.localGroup());
        Vec3 fromMessenger = SupportNodes.hpose(owner, target.local(), target.localGroup());
        Vec3 to;
        Vec3 toMessenger;
        if (target.track().isEmpty()) {
            SupportPoleBlockEntity other = findPole(level, target.other());
            if (other == null) {
                return null;
            }
            to = WireLinks.point(other, target.remote(), target.group());
            toMessenger = SupportNodes.hpose(other, target.remote(), target.group());
        } else {
            to = FrameNodes.point(level, target.other(), target.track(), target.group());
            toMessenger = FrameNodes.messengerPoint(level, target.other(), target.track(),
                    target.group());
        }
        if (from == null || to == null) {
            return null;
        }
        if (fromMessenger == null) {
            fromMessenger = from.add(0.0D, 0.9D, 0.0D);
        }
        if (toMessenger == null) {
            toMessenger = to.add(0.0D, 0.9D, 0.0D);
        }
        return new SpanGeometry(from, to, fromMessenger, toMessenger);
    }

    /** Matching switch outputs around a point. */
    private static List<OutCandidate> switchOuts(Level level, Vec3 around) {
        List<OutCandidate> result = new ArrayList<>();
        for (SupportPoleBlockEntity pole : polesNear(level, around, SWITCH_RADIUS)) {
            if (pole.switchId().isEmpty()) {
                continue;
            }
            for (Map.Entry<String, Vec3> entry : SupportNodes.switchOuts(pole).entrySet()) {
                String digits = JumperGrid.digits(entry.getKey(), "out");
                if (digits != null) {
                    result.add(new OutCandidate(pole.getBlockPos(), entry.getKey(),
                            digits, entry.getValue()));
                }
            }
        }
        return result;
    }

    private static Vec3 modelPoint(Vec3 anchor, Vec3 modelAnchor, Vec3 point,
                                   double scale, double yaw) {
        if (point == null || modelAnchor == null) {
            return null;
        }
        double dx = (point.x - modelAnchor.x) * scale;
        double dy = (point.y - modelAnchor.y) * scale;
        double dz = (point.z - modelAnchor.z) * scale;
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        return new Vec3(anchor.x + dx * cos + dz * sin,
                anchor.y + dy,
                anchor.z - dx * sin + dz * cos);
    }

    private static void message(Player player, String text) {
        if (player != null) {
            player.displayClientMessage(Component.literal(text), true);
        }
    }

    /** True for a port group that carries the messenger itself ({@code hpose*}). */
    private static boolean isMessenger(String group) {
        return group != null && group.toLowerCase(java.util.Locale.ROOT).startsWith("hpose");
    }

    /** Same canonical half rule used by the renderer, so a span is picked once. */
    private static boolean canonical(BlockPos here, BlockPos there, WirePort local, WirePort remote) {
        long a = here.asLong();
        long b = there.asLong();
        if (a != b) {
            return a < b;
        }
        return local.ordinal() < remote.ordinal();
    }

    /** Closest point between a ray and a segment: {@code {rayT, segmentT}} or {@code null}. */
    private static double[] closestOnSegment(Vec3 eye, Vec3 look, Vec3 from, Vec3 to) {
        Vec3 direction = to.subtract(from);
        double vv = direction.lengthSqr();
        if (vv < 1.0E-8D) {
            return null;
        }
        Vec3 w0 = eye.subtract(from);
        double b = look.dot(direction);
        double d = look.dot(w0);
        double e = direction.dot(w0);
        double denominator = vv - b * b;
        if (Math.abs(denominator) < 1.0E-8D) {
            return null;
        }
        double t = (e - b * d) / denominator;
        t = Math.max(0.0D, Math.min(1.0D, t));
        double along = -d + b * t;
        return new double[]{along, t};
    }

    private static SupportPoleBlockEntity findPole(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return null;
        }
        return level.getBlockEntity(pos) instanceof SupportPoleBlockEntity pole ? pole : null;
    }

    /** Support poles in the loaded chunks around a point. */
    private static List<SupportPoleBlockEntity> polesNear(Level level, Vec3 center, int blockRadius) {
        List<SupportPoleBlockEntity> found = new ArrayList<>();
        if (level == null || center == null) {
            return found;
        }
        int chunkRadius = (blockRadius >> 4) + 1;
        int centerX = BlockPos.containing(center).getX() >> 4;
        int centerZ = BlockPos.containing(center).getZ() >> 4;
        double limit = (double) blockRadius * blockRadius;
        for (int chunkX = centerX - chunkRadius; chunkX <= centerX + chunkRadius; chunkX++) {
            for (int chunkZ = centerZ - chunkRadius; chunkZ <= centerZ + chunkRadius; chunkZ++) {
                ChunkAccess chunk = level.getChunkSource()
                        .getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                if (!(chunk instanceof LevelChunk levelChunk)) {
                    continue;
                }
                for (BlockEntity blockEntity : levelChunk.getBlockEntities().values()) {
                    if (blockEntity instanceof SupportPoleBlockEntity pole
                            && pole.getBlockPos().distToCenterSqr(center.x, center.y, center.z) <= limit) {
                        found.add(pole);
                    }
                }
            }
        }
        return found;
    }
}
