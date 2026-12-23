#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <stdlib.h>

typedef void (*TokenCallback)(
    void* user_ctx,
    const uint8_t* utf8_ptr,
    size_t utf8_len,
    int32_t generated_tokens,
    int32_t total_bytes,
    int64_t elapsed_ms
);

extern int32_t story_inspect_model(
    const char* path,
    char* out_json,
    size_t out_cap,
    char* err_buf,
    size_t err_cap
);

extern int32_t story_inspect_tokenizer(
    const char* path,
    char* out_json,
    size_t out_cap,
    char* err_buf,
    size_t err_cap
);

extern int32_t story_quantize_file(
    const char* in_path,
    const char* out_path,
    char* err_buf,
    size_t err_cap
);

extern void* story_load_engine(
    const char* model_path,
    const char* tok_path,
    char* err_buf,
    size_t err_cap
);

extern void story_free_engine(void* handle);
extern void* story_create_stop_flag(void);
extern void story_trigger_stop(void* flag);
extern void story_reset_stop(void* flag);
extern void story_free_stop_flag(void* flag);

extern int32_t story_generate(
    void* handle,
    void* stop_flag,
    const char* prompt_ptr,
    int32_t max_tokens,
    float temp,
    int32_t top_k,
    float top_p,
    float rep_pen,
    uint64_t seed,
    TokenCallback callback,
    void* user_ctx,
    char* err_buf,
    size_t err_cap
);

static void throw_exception(JNIEnv* env, const char* class_name, const char* msg) {
    jclass ex_cls = (*env)->FindClass(env, class_name);
    if (ex_cls != NULL) {
        (*env)->ThrowNew(env, ex_cls, msg);
        (*env)->DeleteLocalRef(env, ex_cls);
    }
}

typedef struct {
    JNIEnv* env;
    jobject listener;
    jmethodID on_token_mid;
    jclass string_cls;
    jmethodID string_ctor;
    jstring utf8_name;
} JniStreamCtx;

static void jni_on_token(
    void* user_ctx,
    const uint8_t* utf8_ptr,
    size_t utf8_len,
    int32_t generated_tokens,
    int32_t total_bytes,
    int64_t elapsed_ms
) {
    JniStreamCtx* ctx = (JniStreamCtx*)user_ctx;
    JNIEnv* env = ctx->env;
    if ((*env)->ExceptionCheck(env)) {
        return;
    }

    jbyteArray byte_arr = (*env)->NewByteArray(env, (jsize)utf8_len);
    if (byte_arr == NULL) {
        return;
    }
    if (utf8_len > 0) {
        (*env)->SetByteArrayRegion(env, byte_arr, 0, (jsize)utf8_len, (const jbyte*)utf8_ptr);
    }

    jstring chunk_str = (jstring)(*env)->NewObject(
        env, ctx->string_cls, ctx->string_ctor, byte_arr, ctx->utf8_name
    );
    (*env)->DeleteLocalRef(env, byte_arr);
    if (chunk_str == NULL) {
        return;
    }

    (*env)->CallVoidMethod(
        env, ctx->listener, ctx->on_token_mid,
        chunk_str, generated_tokens, total_bytes, elapsed_ms
    );
    (*env)->DeleteLocalRef(env, chunk_str);
}

JNIEXPORT jstring JNICALL
Java_com_example_engine_StoryNativeBridge_nativeInspectModel(
    JNIEnv* env, jobject thiz, jstring model_path
) {
    (void)thiz;
    if (model_path == NULL) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Model path is null");
        return NULL;
    }
    const char* path = (*env)->GetStringUTFChars(env, model_path, NULL);
    if (path == NULL) return NULL;

    char json[1024] = {0};
    char err[512] = {0};
    int32_t rc = story_inspect_model(path, json, sizeof(json), err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, model_path, path);

    if (rc != 0) {
        throw_exception(env, "java/lang/IllegalArgumentException", err[0] ? err : "Invalid model file");
        return NULL;
    }
    return (*env)->NewStringUTF(env, json);
}

JNIEXPORT jstring JNICALL
Java_com_example_engine_StoryNativeBridge_nativeInspectTokenizer(
    JNIEnv* env, jobject thiz, jstring tok_path
) {
    (void)thiz;
    if (tok_path == NULL) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Tokenizer path is null");
        return NULL;
    }
    const char* path = (*env)->GetStringUTFChars(env, tok_path, NULL);
    if (path == NULL) return NULL;

    char json[512] = {0};
    char err[512] = {0};
    int32_t rc = story_inspect_tokenizer(path, json, sizeof(json), err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, tok_path, path);

    if (rc != 0) {
        throw_exception(env, "java/lang/IllegalArgumentException", err[0] ? err : "Invalid tokenizer file");
        return NULL;
    }
    return (*env)->NewStringUTF(env, json);
}

JNIEXPORT void JNICALL
Java_com_example_engine_StoryNativeBridge_nativeQuantizeModel(
    JNIEnv* env, jobject thiz, jstring in_path, jstring out_path
) {
    (void)thiz;
    if (in_path == NULL || out_path == NULL) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Paths cannot be null");
        return;
    }
    const char* src = (*env)->GetStringUTFChars(env, in_path, NULL);
    const char* dst = (*env)->GetStringUTFChars(env, out_path, NULL);
    if (src == NULL || dst == NULL) {
        if (src) (*env)->ReleaseStringUTFChars(env, in_path, src);
        if (dst) (*env)->ReleaseStringUTFChars(env, out_path, dst);
        return;
    }

    char err[512] = {0};
    int32_t rc = story_quantize_file(src, dst, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, in_path, src);
    (*env)->ReleaseStringUTFChars(env, out_path, dst);

    if (rc != 0) {
        throw_exception(env, "java/lang/IllegalStateException", err[0] ? err : "Quantization failed");
    }
}

JNIEXPORT jlong JNICALL
Java_com_example_engine_StoryNativeBridge_nativeLoadEngine(
    JNIEnv* env, jobject thiz, jstring model_path, jstring tok_path
) {
    (void)thiz;
    if (model_path == NULL || tok_path == NULL) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Model and tokenizer paths required");
        return 0;
    }
    const char* mp = (*env)->GetStringUTFChars(env, model_path, NULL);
    const char* tp = (*env)->GetStringUTFChars(env, tok_path, NULL);
    if (mp == NULL || tp == NULL) {
        if (mp) (*env)->ReleaseStringUTFChars(env, model_path, mp);
        if (tp) (*env)->ReleaseStringUTFChars(env, tok_path, tp);
        return 0;
    }

    char err[512] = {0};
    void* handle = story_load_engine(mp, tp, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, model_path, mp);
    (*env)->ReleaseStringUTFChars(env, tok_path, tp);

    if (handle == NULL) {
        throw_exception(env, "java/lang/IllegalStateException", err[0] ? err : "Failed to load engine");
        return 0;
    }
    return (jlong)(uintptr_t)handle;
}

JNIEXPORT void JNICALL
Java_com_example_engine_StoryNativeBridge_nativeFreeEngine(
    JNIEnv* env, jobject thiz, jlong handle
) {
    (void)env;
    (void)thiz;
    if (handle != 0) {
        story_free_engine((void*)(uintptr_t)handle);
    }
}

JNIEXPORT jlong JNICALL
Java_com_example_engine_StoryNativeBridge_nativeCreateStopFlag(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    return (jlong)(uintptr_t)story_create_stop_flag();
}

JNIEXPORT void JNICALL
Java_com_example_engine_StoryNativeBridge_nativeTriggerStop(
    JNIEnv* env, jobject thiz, jlong stop_handle
) {
    (void)env;
    (void)thiz;
    if (stop_handle != 0) {
        story_trigger_stop((void*)(uintptr_t)stop_handle);
    }
}

JNIEXPORT void JNICALL
Java_com_example_engine_StoryNativeBridge_nativeResetStop(
    JNIEnv* env, jobject thiz, jlong stop_handle
) {
    (void)env;
    (void)thiz;
    if (stop_handle != 0) {
        story_reset_stop((void*)(uintptr_t)stop_handle);
    }
}

JNIEXPORT void JNICALL
Java_com_example_engine_StoryNativeBridge_nativeFreeStopFlag(
    JNIEnv* env, jobject thiz, jlong stop_handle
) {
    (void)env;
    (void)thiz;
    if (stop_handle != 0) {
        story_free_stop_flag((void*)(uintptr_t)stop_handle);
    }
}

JNIEXPORT jint JNICALL
Java_com_example_engine_StoryNativeBridge_nativeGenerate(
    JNIEnv* env,
    jobject thiz,
    jlong handle,
    jlong stop_handle,
    jstring prompt_j,
    jint max_tokens,
    jfloat temperature,
    jint top_k,
    jfloat top_p,
    jfloat rep_penalty,
    jlong seed,
    jobject listener
) {
    (void)thiz;
    if (handle == 0 || prompt_j == NULL || listener == NULL) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Invalid generate arguments");
        return -1;
    }

    jclass listener_cls = (*env)->GetObjectClass(env, listener);
    jmethodID on_token_mid = (*env)->GetMethodID(env, listener_cls, "onToken", "(Ljava/lang/String;IIJ)V");
    (*env)->DeleteLocalRef(env, listener_cls);
    if (on_token_mid == NULL) {
        return -1;
    }

    jclass string_cls = (*env)->FindClass(env, "java/lang/String");
    jmethodID string_ctor = (*env)->GetMethodID(env, string_cls, "<init>", "([BLjava/lang/String;)V");
    jstring utf8_name = (*env)->NewStringUTF(env, "UTF-8");
    if (string_cls == NULL || string_ctor == NULL || utf8_name == NULL) {
        return -1;
    }

    // Encode prompt as true UTF-8 bytes via String.getBytes("UTF-8") instead of Modified UTF-8
    jmethodID get_bytes_mid = (*env)->GetMethodID(env, string_cls, "getBytes", "(Ljava/lang/String;)[B");
    jbyteArray prompt_bytes = (jbyteArray)(*env)->CallObjectMethod(env, prompt_j, get_bytes_mid, utf8_name);
    if (prompt_bytes == NULL) {
        (*env)->DeleteLocalRef(env, utf8_name);
        (*env)->DeleteLocalRef(env, string_cls);
        return -1;
    }
    jsize prompt_len = (*env)->GetArrayLength(env, prompt_bytes);
    char* prompt_buf = (char*)malloc((size_t)prompt_len + 1);
    if (prompt_buf == NULL) {
        (*env)->DeleteLocalRef(env, prompt_bytes);
        (*env)->DeleteLocalRef(env, utf8_name);
        (*env)->DeleteLocalRef(env, string_cls);
        throw_exception(env, "java/lang/OutOfMemoryError", "Failed to allocate prompt buffer");
        return -1;
    }
    if (prompt_len > 0) {
        (*env)->GetByteArrayRegion(env, prompt_bytes, 0, prompt_len, (jbyte*)prompt_buf);
    }
    prompt_buf[prompt_len] = '\0';
    (*env)->DeleteLocalRef(env, prompt_bytes);

    JniStreamCtx ctx = {
        .env = env,
        .listener = listener,
        .on_token_mid = on_token_mid,
        .string_cls = string_cls,
        .string_ctor = string_ctor,
        .utf8_name = utf8_name
    };

    char err[512] = {0};
    int32_t count = story_generate(
        (void*)(uintptr_t)handle,
        (void*)(uintptr_t)stop_handle,
        prompt_buf,
        max_tokens,
        temperature,
        top_k,
        top_p,
        rep_penalty,
        (uint64_t)seed,
        jni_on_token,
        &ctx,
        err,
        sizeof(err)
    );

    free(prompt_buf);
    (*env)->DeleteLocalRef(env, utf8_name);
    (*env)->DeleteLocalRef(env, string_cls);

    if (count < 0 && !(*env)->ExceptionCheck(env)) {
        throw_exception(env, "java/lang/IllegalStateException", err[0] ? err : "Generation failed");
    }
    return count;
}
