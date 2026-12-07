#include "GpuYuvWriter.h"

#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <GLES2/gl2ext.h>
#include <android/log.h>
#include <nativebase/nativebase.h>

#include <cstddef>
#include <cstring>

namespace guise::camera::probe {
namespace {
constexpr char kTag[] = "GuiseRootCamProbe";
constexpr char kVertex[] = R"(#version 300 es
out vec2 uv;
void main() {
    uv = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
})";
constexpr char kFragment[] = R"(#version 300 es
#extension GL_EXT_YUV_target : require
precision highp float;
uniform sampler2D luma;
uniform sampler2D chroma;
in vec2 uv;
layout(yuv) out vec4 color;
void main() {
    color = vec4(texture(luma, uv).r, texture(chroma, uv).gr, 1.0);
})";

GLuint compileShader(GLenum type, const char* source) {
    const GLuint shader = glCreateShader(type);
    glShaderSource(shader, 1, &source, nullptr);
    glCompileShader(shader);
    GLint status = GL_FALSE;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &status);
    if (status == GL_TRUE) return shader;
    char log[256]{};
    glGetShaderInfoLog(shader, sizeof(log), nullptr, log);
    __android_log_print(ANDROID_LOG_WARN, kTag, "YUV shader: %s", log);
    glDeleteShader(shader);
    return 0;
}

// Restore any EGL state on this camera callback thread.
struct CurrentContext {
    EGLDisplay display = eglGetCurrentDisplay();
    EGLContext context = eglGetCurrentContext();
    EGLSurface draw = eglGetCurrentSurface(EGL_DRAW);
    EGLSurface read = eglGetCurrentSurface(EGL_READ);
    EGLDisplay temporaryDisplay = EGL_NO_DISPLAY;

    ~CurrentContext() {
        if (temporaryDisplay == EGL_NO_DISPLAY) return;
        if (display != EGL_NO_DISPLAY) eglMakeCurrent(display, draw, read, context);
        else eglMakeCurrent(temporaryDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    }
};

class Renderer {
public:
    ~Renderer() {
        // Context destruction releases the GL objects.
        if (context_ != EGL_NO_CONTEXT) eglDestroyContext(display_, context_);
        if (surface_ != EGL_NO_SURFACE) eglDestroySurface(display_, surface_);
    }

    bool draw(ANativeWindowBuffer* buffer, const uint8_t* nv21, uint32_t width, uint32_t height,
              bool reportError) {
        CurrentContext current;
        if (!makeCurrent(current)) return false;
        const EGLImage image = eglCreateImage(display_, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID,
                                             reinterpret_cast<EGLClientBuffer>(buffer), nullptr);
        if (image == EGL_NO_IMAGE) {
            if (reportError) __android_log_print(ANDROID_LOG_WARN, kTag, "YUV EGL image: 0x%x", eglGetError());
            return false;
        }
        GLuint output = 0;
        glGenTextures(1, &output);
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_EXTERNAL_OES, output);
        bindImage_(GL_TEXTURE_EXTERNAL_OES, image);
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer_);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_EXTERNAL_OES, output, 0);
        const GLenum status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
        if (status == GL_FRAMEBUFFER_COMPLETE) {
            upload(0, GL_R8, GL_RED, width, height, nv21);
            upload(1, GL_RG8, GL_RG, width / 2, height / 2, nv21 + size_t(width) * height);
            glViewport(0, 0, width, height);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            glFinish();
        }
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_EXTERNAL_OES, 0, 0);
        glDeleteTextures(1, &output);
        eglDestroyImage(display_, image);
        const GLenum error = glGetError();
        if (reportError) __android_log_print(ANDROID_LOG_INFO, kTag, "YUV GPU status=0x%x error=0x%x", status, error);
        return status == GL_FRAMEBUFFER_COMPLETE && error == GL_NO_ERROR;
    }

private:
    bool makeCurrent(CurrentContext& current) {
        if (unavailable_) return false;
        const bool initializing = context_ == EGL_NO_CONTEXT;
        if (initializing && !createContext()) {
            unavailable_ = true;
            return false;
        }
        if (!eglMakeCurrent(display_, surface_, surface_, context_)) {
            __android_log_print(ANDROID_LOG_WARN, kTag, "YUV eglMakeCurrent: 0x%x", eglGetError());
            unavailable_ = true;
            return false;
        }
        current.temporaryDisplay = display_;
        if (initializing && !createProgram()) {
            unavailable_ = true;
            return false;
        }
        return true;
    }

    bool createContext() {
        display_ = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        const EGLint configSpec[]{EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL_NONE};
        EGLConfig config;
        EGLint count = 0;
        if (!eglInitialize(display_, nullptr, nullptr) ||
                !eglChooseConfig(display_, configSpec, &config, 1, &count) || count != 1) {
            __android_log_print(ANDROID_LOG_WARN, kTag, "YUV EGL initialization: 0x%x", eglGetError());
            return false;
        }
        const EGLint surfaceSpec[]{EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
        const EGLint contextSpec[]{EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
        surface_ = eglCreatePbufferSurface(display_, config, surfaceSpec);
        context_ = eglCreateContext(display_, config, EGL_NO_CONTEXT, contextSpec);
        return surface_ != EGL_NO_SURFACE && context_ != EGL_NO_CONTEXT;
    }

    bool createProgram() {
        const auto* extensions = reinterpret_cast<const char*>(glGetString(GL_EXTENSIONS));
        bindImage_ = reinterpret_cast<PFNGLEGLIMAGETARGETTEXTURE2DOESPROC>(
                eglGetProcAddress("glEGLImageTargetTexture2DOES"));
        if (!extensions || !std::strstr(extensions, "GL_EXT_YUV_target") || !bindImage_) return false;
        const GLuint vertex = compileShader(GL_VERTEX_SHADER, kVertex);
        const GLuint fragment = compileShader(GL_FRAGMENT_SHADER, kFragment);
        program_ = glCreateProgram();
        if (vertex != 0) glAttachShader(program_, vertex);
        if (fragment != 0) glAttachShader(program_, fragment);
        glLinkProgram(program_);
        glDeleteShader(vertex);
        glDeleteShader(fragment);
        GLint linked = GL_FALSE;
        glGetProgramiv(program_, GL_LINK_STATUS, &linked);
        if (linked != GL_TRUE) return false;
        glUseProgram(program_);
        glUniform1i(glGetUniformLocation(program_, "luma"), 0);
        glUniform1i(glGetUniformLocation(program_, "chroma"), 1);
        glGenFramebuffers(1, &framebuffer_);
        glGenTextures(2, inputs_);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        return true;
    }

    void upload(unsigned index, GLint format, GLenum channels, uint32_t width, uint32_t height,
                const uint8_t* pixels) {
        glActiveTexture(GL_TEXTURE0 + index);
        glBindTexture(GL_TEXTURE_2D, inputs_[index]);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexImage2D(GL_TEXTURE_2D, 0, format, width, height, 0, channels, GL_UNSIGNED_BYTE, pixels);
    }

    bool unavailable_ = false;
    EGLDisplay display_ = EGL_NO_DISPLAY;
    EGLContext context_ = EGL_NO_CONTEXT;
    EGLSurface surface_ = EGL_NO_SURFACE;
    PFNGLEGLIMAGETARGETTEXTURE2DOESPROC bindImage_ = nullptr;
    GLuint program_ = 0;
    GLuint framebuffer_ = 0;
    GLuint inputs_[2]{};
};
}

bool drawGpuYuv(const buffer_handle_t* handle, const uint8_t* nv21, uint32_t width,
                uint32_t height, bool reportError) {
    // Camera3OutputStream returns the native window buffer enclosing this handle slot.
    auto* buffer = reinterpret_cast<ANativeWindowBuffer*>(
            reinterpret_cast<uintptr_t>(handle) - offsetof(ANativeWindowBuffer, handle));
    if (buffer->common.magic != ANDROID_NATIVE_BUFFER_MAGIC || buffer->common.version != sizeof(*buffer) ||
            buffer->width != static_cast<int>(width) || buffer->height != static_cast<int>(height)) return false;
    thread_local Renderer renderer;
    return renderer.draw(buffer, nv21, width, height, reportError);
}

}
