#include <jni.h>
#include <memory>
#include <vector>
#include "../audio/OboeAudioEngine.h"

using namespace musicspeed;

namespace {
std::unique_ptr<OboeAudioEngine> gEngine;

OboeAudioEngine* getEngine() {
    if (!gEngine) {
        gEngine = std::make_unique<OboeAudioEngine>();
    }
    return gEngine.get();
}
} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeInit(
    JNIEnv* /*env*/, jobject /*thiz*/, jint sampleRate, jint framesPerBurst
) {
    return getEngine()->initStream(sampleRate, framesPerBurst) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeClose(JNIEnv* /*env*/, jobject /*thiz*/) {
    if (gEngine) {
        gEngine->closeStream();
    }
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeLoadTrackPcm(
    JNIEnv* env, jobject /*thiz*/, jfloatArray pcmStereo, jint numFrames, jint sampleRate
) {
    if (!pcmStereo || numFrames <= 0) {
        getEngine()->clearTrack();
        return;
    }
    jfloat* data = env->GetFloatArrayElements(pcmStereo, nullptr);
    getEngine()->loadTrackPcm(data, numFrames, sampleRate);
    env->ReleaseFloatArrayElements(pcmStereo, data, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeClearTrack(JNIEnv* /*env*/, jobject /*thiz*/) {
    getEngine()->clearTrack();
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeSetStemModeEnabled(
    JNIEnv* /*env*/, jobject /*thiz*/, jboolean enabled
) {
    getEngine()->setStemModeEnabled(enabled == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeLoadStemPcm(
    JNIEnv* env, jobject /*thiz*/, jint stemIndex, jfloatArray pcmStereo, jint numFrames
) {
    if (!pcmStereo || numFrames <= 0) return;
    jfloat* data = env->GetFloatArrayElements(pcmStereo, nullptr);
    getEngine()->loadStemPcm(stemIndex, data, numFrames);
    env->ReleaseFloatArrayElements(pcmStereo, data, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeClearStems(JNIEnv* /*env*/, jobject /*thiz*/) {
    getEngine()->clearStems();
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeSetStemState(
    JNIEnv* /*env*/, jobject /*thiz*/, jint stemIndex, jboolean enabled, jboolean muted, jboolean solo, jfloat volume
) {
    getEngine()->setStemState(stemIndex, enabled == JNI_TRUE, muted == JNI_TRUE, solo == JNI_TRUE, volume);
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativePlay(JNIEnv* /*env*/, jobject /*thiz*/) {
    getEngine()->play();
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativePause(JNIEnv* /*env*/, jobject /*thiz*/) {
    getEngine()->pause();
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeStop(JNIEnv* /*env*/, jobject /*thiz*/) {
    getEngine()->stop();
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeSeekToMs(JNIEnv* /*env*/, jobject /*thiz*/, jdouble positionMs) {
    getEngine()->seekToMs(positionMs);
}

JNIEXPORT jboolean JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeIsPlaying(JNIEnv* /*env*/, jobject /*thiz*/) {
    return getEngine()->isPlaying() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jdouble JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeGetPositionMs(JNIEnv* /*env*/, jobject /*thiz*/) {
    return getEngine()->getPositionMs();
}

JNIEXPORT jdouble JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeGetDurationMs(JNIEnv* /*env*/, jobject /*thiz*/) {
    return getEngine()->getDurationMs();
}

JNIEXPORT jboolean JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeConsumeTrackFinished(JNIEnv* /*env*/, jobject /*thiz*/) {
    return getEngine()->consumeTrackFinished() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeSetTimePitchParams(
    JNIEnv* /*env*/, jobject /*thiz*/,
    jfloat tempoPercent, jfloat pitchSemitones, jboolean linkTempoPitch,
    jboolean formantEnabled, jboolean formantAuto, jfloat manualFormantSemitones
) {
    getEngine()->setTimePitchParams(
        tempoPercent, pitchSemitones, linkTempoPitch == JNI_TRUE,
        formantEnabled == JNI_TRUE, formantAuto == JNI_TRUE, manualFormantSemitones
    );
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeSetReverse(JNIEnv* /*env*/, jobject /*thiz*/, jboolean reverse) {
    getEngine()->setReverse(reverse == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeSetLoopParams(
    JNIEnv* /*env*/, jobject /*thiz*/, jboolean enabled, jdouble startMs, jdouble endMs
) {
    getEngine()->setLoopParams(enabled == JNI_TRUE, startMs, endMs);
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeSetEqParams(
    JNIEnv* env, jobject /*thiz*/, jboolean enabled, jfloat preampDb, jfloatArray bandGainsDb
) {
    getEngine()->setEqEnabled(enabled == JNI_TRUE);
    getEngine()->setEqPreampDb(preampDb);
    if (bandGainsDb) {
        jfloat* gains = env->GetFloatArrayElements(bandGainsDb, nullptr);
        jsize len = env->GetArrayLength(bandGainsDb);
        getEngine()->setEqAllBandsDb(gains, len);
        env->ReleaseFloatArrayElements(bandGainsDb, gains, JNI_ABORT);
    }
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeSetEffectsParams(
    JNIEnv* /*env*/, jobject /*thiz*/,
    jfloat preampDb, jfloat stereoBalance, jboolean monoOutput, jboolean stereoInvert,
    jboolean vocalReducerEnabled, jfloat vocalReducerStrength,
    jboolean flangerEnabled, jfloat flangerRateHz, jfloat flangerDepth, jfloat flangerFeedback, jfloat flangerMix, jboolean flangerBpmSync,
    jboolean echoEnabled, jfloat echoDelayMs, jfloat echoFeedback, jfloat echoMix, jboolean echoBpmSync, jint echoSyncDivision,
    jboolean reverbEnabled, jfloat reverbRoomSize, jfloat reverbDamping, jfloat reverbMix,
    jboolean compressorEnabled, jfloat compThresholdDb, jfloat compRatio, jfloat compAttackMs, jfloat compReleaseMs, jfloat compMakeupDb,
    jboolean limiterEnabled, jfloat limiterCeilingDb, jfloat currentBpm
) {
    EffectsParams p;
    p.preampDb = preampDb;
    p.stereoBalance = stereoBalance;
    p.monoOutput = monoOutput == JNI_TRUE;
    p.stereoInvert = stereoInvert == JNI_TRUE;
    p.vocalReducerEnabled = vocalReducerEnabled == JNI_TRUE;
    p.vocalReducerStrength = vocalReducerStrength;
    p.flangerEnabled = flangerEnabled == JNI_TRUE;
    p.flangerRateHz = flangerRateHz;
    p.flangerDepth = flangerDepth;
    p.flangerFeedback = flangerFeedback;
    p.flangerMix = flangerMix;
    p.flangerBpmSync = flangerBpmSync == JNI_TRUE;
    p.echoEnabled = echoEnabled == JNI_TRUE;
    p.echoDelayMs = echoDelayMs;
    p.echoFeedback = echoFeedback;
    p.echoMix = echoMix;
    p.echoBpmSync = echoBpmSync == JNI_TRUE;
    p.echoSyncDivision = echoSyncDivision;
    p.reverbEnabled = reverbEnabled == JNI_TRUE;
    p.reverbRoomSize = reverbRoomSize;
    p.reverbDamping = reverbDamping;
    p.reverbMix = reverbMix;
    p.compressorEnabled = compressorEnabled == JNI_TRUE;
    p.compThresholdDb = compThresholdDb;
    p.compRatio = compRatio;
    p.compAttackMs = compAttackMs;
    p.compReleaseMs = compReleaseMs;
    p.compMakeupDb = compMakeupDb;
    p.limiterEnabled = limiterEnabled == JNI_TRUE;
    p.limiterCeilingDb = limiterCeilingDb;
    p.currentBpm = currentBpm;
    getEngine()->setEffectsParams(p);
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeSetMetronomeParams(
    JNIEnv* /*env*/, jobject /*thiz*/,
    jboolean enabled, jfloat bpm, jfloat volume, jint beatsPerBar, jint soundType, jint countInBars
) {
    getEngine()->setMetronomeParams(enabled == JNI_TRUE, bpm, volume, beatsPerBar, soundType, countInBars);
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeTriggerCountIn(JNIEnv* /*env*/, jobject /*thiz*/) {
    getEngine()->triggerMetronomeCountIn();
}

JNIEXPORT jint JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeGetMetronomeBeatIndex(JNIEnv* /*env*/, jobject /*thiz*/) {
    return getEngine()->getMetronomeBeatIndex();
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeAnalyzeTrack(JNIEnv* env, jobject /*thiz*/) {
    const AnalysisResult r = getEngine()->analyzeLoadedTrack();
    jfloatArray arr = env->NewFloatArray(7);
    float vals[7] = {
        r.bpm,
        r.bpmConfidence,
        r.beatOffsetSeconds,
        static_cast<float>(r.keyIndex),
        r.isMinor ? 1.0f : 0.0f,
        r.keyConfidence,
        r.a4TuningHz
    };
    env->SetFloatArrayRegion(arr, 0, 7, vals);
    return arr;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeRenderOffline(
    JNIEnv* env, jobject /*thiz*/, jdouble startMs, jdouble endMs
) {
    int sr = 44100;
    std::vector<float> pcm = getEngine()->renderOffline(startMs, endMs, &sr);
    if (pcm.empty()) return nullptr;
    jfloatArray arr = env->NewFloatArray(static_cast<jsize>(pcm.size()));
    if (!arr) return nullptr;
    env->SetFloatArrayRegion(arr, 0, static_cast<jsize>(pcm.size()), pcm.data());
    return arr;
}

} // extern "C"
