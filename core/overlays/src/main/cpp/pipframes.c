#include <android/bitmap.h>
#include <jni.h>
#include <stdint.h>

typedef struct {
    const uint8_t *base;
    int row, step;
} Plane;

static int load_plane(JNIEnv *env, Plane *p, jobject buffer, int stride, int step, int x, int y) {
    if (!buffer || stride <= 0 || step <= 0 || x < 0 || y < 0) return 0;
    p->base = (*env)->GetDirectBufferAddress(env, buffer);
    p->row = stride;
    p->step = step;
    return p->base && (int64_t)y * stride + (int64_t)x * step <
        (*env)->GetDirectBufferCapacity(env, buffer);
}

static inline uint8_t clamp8(int v) {
    return v < 0 ? 0 : (v > 255 ? 255 : v);
}

// Convert only the pixels needed at the layer's display resolution. Plane strides
// come from MediaCodec (planar and interleaved YUV_420_888 are both valid).
JNIEXPORT jboolean JNICALL
Java_com_yourorg_appname_core_overlays_PipPixels_convert(
    JNIEnv *env, jobject self, jobject target,
    jobject ybuf, jint yr, jint ys, jobject ubuf, jint ur, jint us,
    jobject vbuf, jint vr, jint vs, jint left, jint top, jint right, jint bottom,
    jint rotation, jboolean full, jboolean hd) {
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, target, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || left < 0 || top < 0 ||
        right <= left || bottom <= top || right > 65536 || bottom > 65536) return JNI_FALSE;
    Plane Y, U, V;
    if (!load_plane(env, &Y, ybuf, yr, ys, right - 1, bottom - 1) ||
        !load_plane(env, &U, ubuf, ur, us, (right - 1)/2, (bottom - 1)/2) ||
        !load_plane(env, &V, vbuf, vr, vs, (right - 1)/2, (bottom - 1)/2)) return JNI_FALSE;
    void *pixels;
    if (AndroidBitmap_lockPixels(env, target, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) return JNI_FALSE;
    const int width = right - left, height = bottom - top;
    const int swap = rotation == 90 || rotation == 270;
    const int rw = swap ? height : width, rh = swap ? width : height;
    const int rv = full ? (hd ? 403 : 359) : (hd ? 459 : 409);
    const int gu = full ? (hd ? 48 : 88) : (hd ? 55 : 100);
    const int gv = full ? (hd ? 120 : 183) : (hd ? 136 : 208);
    const int bu = full ? (hd ? 475 : 454) : (hd ? 541 : 516);
    for (uint32_t j = 0; j < info.height; ++j) {
        uint8_t *dst = (uint8_t *)pixels + j * info.stride;
        int b = (2*j+1)*rh/(2*info.height);
        for (uint32_t i = 0; i < info.width; ++i) {
            int a = (2*i+1)*rw/(2*info.width);
            int x = swap ? b : a, y = swap ? a : b;
            if (rotation == 180 || rotation == 270) x = width-1-x;
            if (rotation == 90 || rotation == 180) y = height-1-y;
            x += left;
            y += top;
            int luma = Y.base[(size_t)y*Y.row + (size_t)x*Y.step];
            int u = U.base[(size_t)(y/2)*U.row + (size_t)(x/2)*U.step] - 128;
            int v = V.base[(size_t)(y/2)*V.row + (size_t)(x/2)*V.step] - 128;
            int c = (full ? 256*luma : 298*(luma-16)) + 128;
            *dst++ = clamp8((c + rv*v) >> 8);
            *dst++ = clamp8((c - gu*u - gv*v) >> 8);
            *dst++ = clamp8((c + bu*u) >> 8);
            *dst++ = 255;
        }
    }
    AndroidBitmap_unlockPixels(env, target);
    return JNI_TRUE;
}
