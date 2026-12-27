// ============================================================
//  include/animation/animation.h  —  窗口动画 & 灵动岛胶囊引擎
//  作用：与帧率无关的平滑形变 + 顶部黑胶囊 + 红绿灯三点
// ============================================================

#pragma once
#include "imgui.h"
#include "imgui_internal.h"
#include <cmath>
#include <algorithm>

// ---------- 胶囊外观状态（由 draw_Gui.cpp 每帧写入）----------
struct CapsuleLook {
    ImTextureID avatar = 0;        // 圆形头像纹理
    const char* notice = nullptr;  // 临时提示（功能开启/关闭）
    float noticeAlpha = 0.0f;      // 提示淡入淡出
    bool lightTheme = true;
};
extern CapsuleLook g_Capsule;
extern float g_AnimK;   // 动画阻尼系数（调节页可实时改，越大越快）

// ---------- 辅助：两点距离 ----------
inline float dist2D(float x1, float y1, float x2, float y2) {
    float dx = x1 - x2, dy = y1 - y2;
    return std::sqrt(dx * dx + dy * dy);
}

// ============================================================
//  1. 极致丝滑：与帧率无关的指数阻尼插值
//     用 1-exp(-k*dt) 而不是 k*dt，掉帧/高刷都不会过冲或顿挫
// ============================================================
inline float SmoothFactor(float k, float dt) {
    const float clamped = std::min(0.05f, std::max(0.0f, dt));  // 掉帧保护
    return 1.0f - std::exp(-k * clamped);
}
inline void Anim_Float(float& curr, float target, float k, float dt) {
    curr += (target - curr) * SmoothFactor(k, dt);
    if (fabsf(curr - target) < 0.05f) curr = target;
}

// ---------- 2. 窗口形态枚举 ----------
enum AnimState {
    STATE_MINIMIZED,  // 顶部胶囊迷你模式
    STATE_FULL        // 完整窗口模式
};

// ---------- 3. 灵动岛状态存储 ----------
struct IslandContext {
    AnimState state         = STATE_FULL;
    bool      transitioning = false;

    float curX = 100, curY = 200;           // 窗口当前坐标
    float curW = 860, curH = 720;           // 窗口当前宽高
    float contentAlpha = 1.0f;              // 内容透明度

    float userX = -1, userY = 200;          // 用户最后拖拽到的位置
    float userW = 860, userH = 720;         // 用户最后缩放到的尺寸

    // ---- 胶囊固定尺寸（黑色加大灵动岛）----
    static constexpr float islandW = 480.0f;
    static constexpr float islandH = 82.0f;
    static constexpr float islandY = 132.0f;           // 竖屏：下移避开状态栏/前摄
    static constexpr float islandYLandscape = 26.0f;   // 横屏：顶部居中

    // ---- 内容淡入淡出阻尼 ----
    static constexpr float kAlpha = 16.0f;

    // ---- 左上角三点那一片：长按拖动 ----
    bool  dragPending = false;
    bool  dragging = false;
    bool  tapConsumed = false;
    float holdTime = 0.0f;
    float dragStartX = 0.0f, dragStartY = 0.0f;
    float dragOriginX = 0.0f, dragOriginY = 0.0f;
    static constexpr float kHoldSeconds = 0.30f;
    static constexpr float kDragAreaW = 148.0f;
    static constexpr float kDragAreaH = 64.0f;
    static constexpr float kTapThreshold = 46.0f;
};

// ============================================================
//  4. 动画更新：位置/尺寸/内容透明度一起收敛，避免提前结束造成跳变
// ============================================================
inline bool Island_UpdateTarget(IslandContext& ctx, float screenW, float screenH, float dt) {
    const float safeDt = std::min(0.05f, std::max(0.0f, dt));

    // ---- 左上角三点"那一片"长按拖动 ----
    if (ctx.state == STATE_FULL && !ctx.transitioning) {
        ImGuiIO& io = ImGui::GetIO();
        const ImVec2 m = io.MousePos;
        const bool inArea = m.x >= ctx.userX && m.x <= ctx.userX + IslandContext::kDragAreaW
                         && m.y >= ctx.userY && m.y <= ctx.userY + IslandContext::kDragAreaH;
        if (ImGui::IsMouseClicked(ImGuiMouseButton_Left) && inArea) {
            ctx.dragPending = true; ctx.dragging = false; ctx.tapConsumed = false;
            ctx.holdTime = 0.0f;
            ctx.dragStartX = m.x;  ctx.dragStartY = m.y;
            ctx.dragOriginX = ctx.userX; ctx.dragOriginY = ctx.userY;
        }
        if (ctx.dragPending && ImGui::IsMouseDown(ImGuiMouseButton_Left)) {
            ctx.holdTime += safeDt;
            if (ctx.holdTime >= IslandContext::kHoldSeconds) {
                ctx.dragging = true; ctx.dragPending = false; ctx.tapConsumed = true;
            }
        }
        if (ctx.dragging && ImGui::IsMouseDown(ImGuiMouseButton_Left)) {
            float nx = ctx.dragOriginX + (m.x - ctx.dragStartX);
            float ny = ctx.dragOriginY + (m.y - ctx.dragStartY);
            ctx.userX = std::max(0.0f, std::min(nx, screenW - ctx.userW));
            ctx.userY = std::max(0.0f, std::min(ny, screenH - ctx.userH));
        }
        if (ImGui::IsMouseReleased(ImGuiMouseButton_Left)) {
            ctx.dragPending = false; ctx.dragging = false; ctx.holdTime = 0.0f;
        }
    }

    // ---- 目标值：紧凑对称、无大片死灰空白 ----
    float tx, ty, tw, th, ta;
    if (ctx.state == STATE_MINIMIZED) {
        tw = ctx.islandW;
        th = ctx.islandH;
        tx = (screenW - tw) * 0.5f;
        ty = (screenH >= screenW) ? ctx.islandY : ctx.islandYLandscape;
        ta = 0.0f;
    } else {
        const bool portrait = screenH >= screenW;
        const float margin = 28.0f;
        float fullW, fullH;
        if (portrait) {
            // 竖屏：竖长矩形但紧凑饱满，左右宽一点不超屏，高度适中不空荡
            fullW = std::min(screenW * 0.90f, screenW - margin);
            fullH = std::max(fullW * 0.88f, std::min(screenH * 0.44f, 1080.0f));
            fullH = std::min(fullH, screenH - margin * 2.0f - IslandContext::islandY);
        } else {
            // 横屏：居中紧凑宽面板（接近图三比例）
            fullW = std::min(screenW * 0.68f, 1380.0f);
            fullH = std::min(screenH * 0.72f, 760.0f);
            fullW = std::min(fullW, screenW - margin);
            fullH = std::min(fullH, screenH - margin * 2.0f);
        }
        fullW = std::max(fullW, 560.0f);
        fullH = std::max(fullH, 420.0f);

        static bool lastPortrait = true;
        static bool firstLayout = true;
        if (firstLayout || lastPortrait != portrait || ctx.userX < 0.0f) {
            ctx.userX = (screenW - fullW) * 0.5f;
            ctx.userY = (screenH - fullH) * 0.5f + (portrait ? 20.0f : 32.0f);
            lastPortrait = portrait; firstLayout = false;
        }
        ctx.userW = fullW; ctx.userH = fullH;
        ctx.userX = std::max(0.0f, std::min(ctx.userX, screenW - fullW));
        ctx.userY = std::max(0.0f, std::min(ctx.userY, screenH - fullH));
        tw = fullW; th = fullH; tx = ctx.userX; ty = ctx.userY; ta = 1.0f;
    }

    // ---- 动画中：五个量全部同步插值 ----
    if (ctx.transitioning) {
        Anim_Float(ctx.curX, tx, g_AnimK, safeDt);
        Anim_Float(ctx.curY, ty, g_AnimK, safeDt);
        Anim_Float(ctx.curW, tw, g_AnimK, safeDt);
        Anim_Float(ctx.curH, th, g_AnimK, safeDt);
        Anim_Float(ctx.contentAlpha, ta, IslandContext::kAlpha, safeDt);

        ImGui::SetNextWindowPos(ImVec2(ctx.curX, ctx.curY));
        ImGui::SetNextWindowSize(ImVec2(ctx.curW, ctx.curH));

        if (fabsf(ctx.curX - tx) < 0.4f && fabsf(ctx.curY - ty) < 0.4f &&
            fabsf(ctx.curW - tw) < 0.4f && fabsf(ctx.curH - th) < 0.4f &&
            fabsf(ctx.contentAlpha - ta) < 0.01f) {
            ctx.curX = tx; ctx.curY = ty; ctx.curW = tw; ctx.curH = th;
            ctx.contentAlpha = ta;
            ctx.transitioning = false;
        }
        return true;
    }

    // ---- 稳态：直接锁定 ----
    if (ctx.state == STATE_MINIMIZED) {
        ImGui::SetNextWindowPos(ImVec2(tx, ty));
        ImGui::SetNextWindowSize(ImVec2(tw, th));
    } else {
        ImGui::SetNextWindowPos(ImVec2(ctx.userX, ctx.userY), ImGuiCond_Always);
        ImGui::SetNextWindowSize(ImVec2(ctx.userW, ctx.userH), ImGuiCond_Always);
    }
    return false;
}

// ============================================================
//  5. 顶部胶囊（纯黑、无常驻文字）：
//     左：圆形头像 → 中：临时通知 → 右中：跳动音乐波浪 → 右端：展开/收起箭头
// ============================================================
inline void Island_DrawCapsuleVisual(ImDrawList* dl, ImVec2 pos, ImVec2 size, float time) {
    const float r = size.y * 0.5f;
    const ImVec2 pMax(pos.x + size.x, pos.y + size.y);

    // 柔和悬浮阴影
    dl->AddRectFilled(ImVec2(pos.x + 2, pos.y + 8), ImVec2(pMax.x - 2, pMax.y + 10),
                      IM_COL32(0, 0, 0, 42), r + 2);
    dl->AddRectFilled(ImVec2(pos.x, pos.y + 3), ImVec2(pMax.x, pMax.y + 4),
                      IM_COL32(0, 0, 0, 58), r);

    // 纯黑胶囊主体
    dl->AddRectFilled(pos, pMax, IM_COL32(12, 12, 15, 246), r);

    // 精致高光细边
    dl->AddRect(pos, pMax, IM_COL32(255, 255, 255, 38), r, 0, 1.5f);

    // 左：圆形头像 + 细白描边圈
    const float pad = 9.0f;
    const float av = size.y - pad * 2.0f;
    const ImVec2 avMin(pos.x + pad, pos.y + pad);
    const ImVec2 avMax(avMin.x + av, avMin.y + av);
    const ImVec2 avCenter((avMin.x + avMax.x) * 0.5f, (avMin.y + avMax.y) * 0.5f);
    if (g_Capsule.avatar != 0) {
        dl->AddImage(g_Capsule.avatar, avMin, avMax);
    } else {
        dl->AddCircleFilled(avCenter, av * 0.5f, IM_COL32(72, 148, 255, 255), 32);
    }
    dl->AddCircle(avCenter, av * 0.5f + 0.5f, IM_COL32(255, 255, 255, 65), 32, 1.5f);

    // 跳动音乐波浪（右侧固定区域，先算出 X，保证不和通知文字打架）
    const int bars = 5;
    const float barW = 5.5f, barGap = 5.5f;
    const float waveW = bars * barW + (bars - 1) * barGap;
    const float rightArrowX = pos.x + size.x - 28.0f;
    const float waveRight = rightArrowX - 24.0f;
    const float waveLeft = waveRight - waveW;
    const float cy = pos.y + size.y * 0.5f;

    // 中：临时通知（严格居于头像与波浪之间）
    const bool hasNotice = (g_Capsule.notice && g_Capsule.notice[0] && g_Capsule.noticeAlpha > 0.01f);
    const float textZoneLeft = avMax.x + 14.0f;
    const float textZoneRight = waveLeft - 14.0f;
    if (hasNotice && textZoneRight > textZoneLeft) {
        const ImVec2 ts = ImGui::CalcTextSize(g_Capsule.notice);
        float tx = textZoneLeft + std::max(0.0f, (textZoneRight - textZoneLeft - ts.x) * 0.5f);
        float ty = pos.y + (size.y - ts.y) * 0.5f;
        const ImU32 col = IM_COL32(248, 250, 255, (int)(g_Capsule.noticeAlpha * 255));
        dl->PushClipRect(ImVec2(textZoneLeft, pos.y), ImVec2(textZoneRight, pMax.y), true);
        dl->AddText(ImVec2(tx, ty), col, g_Capsule.notice);
        dl->PopClipRect();
    }

    // 绘制 5 根跳动音乐波浪（柔和蓝青色）
    for (int i = 0; i < bars; ++i) {
        const float phase = time * 8.2f + i * 0.9f;
        const float amp = 0.5f + 0.5f * sinf(phase);
        const float mod = 0.58f + 0.42f * sinf(time * 2.1f + i * 1.1f);
        const float h = 10.0f + 24.0f * amp * mod;
        const float x = waveLeft + i * (barW + barGap);
        const ImU32 barCol = IM_COL32(100 + i * 18, 195 + i * 8, 255, 240);
        dl->AddRectFilled(ImVec2(x, cy - h * 0.5f), ImVec2(x + barW, cy + h * 0.5f),
                          barCol, barW * 0.5f);
    }

    // 右端：无字箭头
    dl->AddLine(ImVec2(rightArrowX - 6, cy - 6), ImVec2(rightArrowX + 1, cy),
                IM_COL32(220, 224, 232, 215), 2.6f);
    dl->AddLine(ImVec2(rightArrowX + 1, cy), ImVec2(rightArrowX - 6, cy + 6),
                IM_COL32(220, 224, 232, 215), 2.6f);
}

// 命中整条矩形（轻微外扩，避免边缘点不中）
inline bool Island_CapsuleHit(ImVec2 pos, ImVec2 size) {
    if (!ImGui::IsMouseReleased(ImGuiMouseButton_Left)) return false;
    const ImVec2 m = ImGui::GetIO().MousePos;
    return m.x >= pos.x - 8 && m.x <= pos.x + size.x + 8
        && m.y >= pos.y - 10 && m.y <= pos.y + size.y + 10;
}

inline bool Island_DrawMiniBar(ImDrawList* dl, ImVec2 pos, ImVec2 size,
                               const char*, float time) {
    Island_DrawCapsuleVisual(dl, pos, size, time);
    return Island_CapsuleHit(pos, size);
}

inline ImVec2 Island_CapsulePos(float screenW, float screenH) {
    const bool portrait = screenH >= screenW;
    return ImVec2((screenW - IslandContext::islandW) * 0.5f,
                  portrait ? IslandContext::islandY : IslandContext::islandYLandscape);
}

// ============================================================
//  6. 红绿灯三点（最小化按钮）：松手短按判定
// ============================================================
inline bool Island_DrawTrafficLights(ImVec2 winPos, bool allowTap = true) {
    const float visR = 8.5f;
    float cx[3] = { winPos.x + 32, winPos.x + 56, winPos.x + 80 };
    float cy    = winPos.y + 30;

    ImDrawList* dl = ImGui::GetWindowDrawList();
    dl->AddCircleFilled(ImVec2(cx[0], cy), visR, IM_COL32(255, 95, 87, 255), 24);
    dl->AddCircleFilled(ImVec2(cx[1], cy), visR, IM_COL32(255, 189, 46, 255), 24);
    dl->AddCircleFilled(ImVec2(cx[2], cy), visR, IM_COL32(39, 201, 63, 255), 24);
    dl->AddCircle(ImVec2(cx[0], cy), visR, IM_COL32(0, 0, 0, 28), 24, 1.0f);
    dl->AddCircle(ImVec2(cx[1], cy), visR, IM_COL32(0, 0, 0, 28), 24, 1.0f);
    dl->AddCircle(ImVec2(cx[2], cy), visR, IM_COL32(0, 0, 0, 28), 24, 1.0f);

    ImGuiIO& io = ImGui::GetIO();
    if (allowTap && ImGui::IsMouseReleased(0)) {
        for (int i = 0; i < 3; i++) {
            if (dist2D(io.MousePos.x, io.MousePos.y, cx[i], cy) <= IslandContext::kTapThreshold)
                return true;
        }
    }
    return false;
}
