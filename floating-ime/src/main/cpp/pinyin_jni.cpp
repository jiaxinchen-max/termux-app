#include <jni.h>
#include <cstring>
#include "pinyinime.h"
#include "spellingtrie.h"

using namespace ime_pinyin;
static bool opened = false;
static size_t choices = 0;

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_termux_floatingime_NativePinyinDecoder_spellingsNative(JNIEnv* env, jclass) {
    auto& trie = SpellingTrie::get_instance();
    const size_t count = opened ? trie.get_spelling_num() : 0;
    jclass string_class = env->FindClass("java/lang/String");
    if (!string_class) return nullptr;
    jobjectArray result = env->NewObjectArray(static_cast<jsize>(count), string_class, nullptr);
    env->DeleteLocalRef(string_class);
    if (!result) return nullptr;
    for (size_t i = 0; i < count; ++i) {
        const char* word = trie.get_spelling_str(static_cast<uint16>(kFullSplIdStart + i));
        jstring value = env->NewStringUTF(word ? word : "");
        if (!value) return nullptr;
        env->SetObjectArrayElement(result, static_cast<jsize>(i), value);
        env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) return nullptr;
    }
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_termux_floatingime_NativePinyinDecoder_openNative(JNIEnv* env, jclass, jstring file) {
    if (!file) return false;
    const char* path = env->GetStringUTFChars(file, nullptr);
    if (!path) return false;
    if (opened) im_close_decoder();
    // The upstream engine disables its user dictionary when loading it fails.
    // An empty filename cannot create a file: no learned input is persisted.
    opened = im_open_decoder(path, "");
    env->ReleaseStringUTFChars(file, path);
    choices = 0;
    if (opened) im_set_max_lens(32, 16);
    else im_close_decoder();
    return opened;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_termux_floatingime_NativePinyinDecoder_searchNative(JNIEnv* env, jclass, jstring input) {
    if (!opened || !input) return 0;
    im_reset_search();
    choices = 0;
    jsize len = env->GetStringLength(input);
    if (len <= 0 || len > 32) return 0;
    const char* raw = env->GetStringUTFChars(input, nullptr);
    if (!raw) return 0;
    bool valid = std::strlen(raw) == static_cast<size_t>(len);
    for (jsize i = 0; valid && i < len; ++i)
        valid = (raw[i] >= 'a' && raw[i] <= 'z') || raw[i] == '\'';
    if (valid) choices = im_search(raw, len);
    env->ReleaseStringUTFChars(input, raw);
    return static_cast<jint>(choices);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_termux_floatingime_NativePinyinDecoder_candidateNative(JNIEnv* env, jclass, jint index) {
    if (!opened || index < 0 || static_cast<size_t>(index) >= choices) return env->NewStringUTF("");
    char16 buffer[64] = {};
    if (!im_get_candidate(index, buffer, 64)) return env->NewStringUTF("");
    size_t len = 0;
    while (len < 63 && buffer[len]) ++len;
    return env->NewString(reinterpret_cast<const jchar*>(buffer), static_cast<jsize>(len));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_termux_floatingime_NativePinyinDecoder_chooseNative(JNIEnv*, jclass, jint index) {
    if (!opened || index < 0 || static_cast<size_t>(index) >= choices) return static_cast<jint>(choices);
    choices = im_choose(index);
    return static_cast<jint>(choices);
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_termux_floatingime_NativePinyinDecoder_stateNative(JNIEnv* env, jclass) {
    jint state[4] = {};
    if (opened && choices > 0) {
        size_t decoded = 0;
        im_get_sps_str(&decoded);
        const uint16* starts = nullptr;
        size_t syllables = im_get_spl_start_pos(starts);
        size_t fixed = im_get_fixed_len();
        state[0] = static_cast<jint>(fixed);
        state[1] = static_cast<jint>(syllables);
        state[2] = static_cast<jint>(decoded);
        state[3] = starts && fixed <= syllables ? starts[fixed] : 0;
    }
    jintArray result = env->NewIntArray(4);
    if (result) env->SetIntArrayRegion(result, 0, 4, state);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_termux_floatingime_NativePinyinDecoder_closeNative(JNIEnv*, jclass) {
    if (opened) im_close_decoder();
    opened = false;
    choices = 0;
}
