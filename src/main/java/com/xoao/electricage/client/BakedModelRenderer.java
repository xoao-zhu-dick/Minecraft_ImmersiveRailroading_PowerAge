package com.xoao.electricage.client;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

/**
 * Cached GPU geometry for the placed support assemblies.
 *
 * <p>The immediate renderer re-transforms and re-emits every triangle of every
 * model each frame, which is what made a handful of assemblies expensive. Each
 * distinct model is instead converted to one static vertex buffer the first
 * time it is drawn and then rendered with a single draw call, so moving the
 * camera no longer costs per-vertex work on the CPU.</p>
 *
 * <p>Vertices are baked with full-bright light because a shared buffer cannot
 * carry per-block lighting.</p>
 */
final class BakedModelRenderer {
    private static final Map<String, Baked> CACHE = new ConcurrentHashMap<>();
    private static Matrix4f projection;

    private BakedModelRenderer() {
    }

    /** Projection matrix of the current frame, set by the level renderer. */
    static void setProjection(Matrix4f matrix) {
        projection = matrix;
    }

    /** Draws the cached buffer of one model at the current pose. */
    static boolean render(PoseStack poseStack, String modelPath) {
        if (projection == null) {
            return false;
        }
        Baked baked = CACHE.get(modelPath);
        if (baked == null) {
            baked = bake(modelPath);
            if (baked == null) {
                return false;
            }
            CACHE.put(modelPath, baked);
        }
        // The level pose stack only carries the per-object translation; the
        // camera rotation lives in RenderSystem's model-view matrix, which the
        // immediate path applies at draw time. A direct draw must combine both
        // or the model stays glued to the screen.
        Matrix4f matrix = new Matrix4f(RenderSystem.getModelViewMatrix());
        matrix.mul(poseStack.last().pose());
        baked.type().setupRenderState();
        baked.buffer().bind();
        baked.buffer().drawWithShader(matrix, projection, RenderSystem.getShader());
        VertexBuffer.unbind();
        baked.type().clearRenderState();
        return true;
    }

    private static Baked bake(String modelPath) {
        RenderType type = ObjModelRenderer.worldRenderType(modelPath);
        if (type == null) {
            return null;
        }
        ByteBufferBuilder bytes = new ByteBufferBuilder(1536);
        BufferBuilder builder = new BufferBuilder(bytes, type.mode(), type.format());
        MultiBufferSource source = ignored -> builder;
        RenderType used = ObjModelRenderer.renderWorld(new PoseStack(), source, modelPath,
                1.0F, 1.0F, 1.0F, 1.0F, LightTexture.FULL_BRIGHT, false);
        if (used == null) {
            bytes.close();
            return null;
        }
        MeshData mesh = builder.buildOrThrow();
        VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        buffer.bind();
        // upload() consumes and closes the mesh data.
        buffer.upload(mesh);
        VertexBuffer.unbind();
        return new Baked(type, buffer);
    }

    /** Drops every cached buffer; call on resource reload. */
    static void clear() {
        Map<String, Baked> old = new HashMap<>(CACHE);
        CACHE.clear();
        if (old.isEmpty()) {
            return;
        }
        // Closing GL buffers must happen on the render thread.
        RenderSystem.recordRenderCall(() -> {
            for (Baked baked : old.values()) {
                baked.buffer().close();
            }
        });
    }

    private record Baked(RenderType type, VertexBuffer buffer) {
    }
}
