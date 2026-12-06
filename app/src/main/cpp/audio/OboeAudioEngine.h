#pragma once

#include <oboe/Oboe.h>
#include <array>
#include <atomic>
#include <cstdint>
#include <mutex>
#include <vector>
#include "../dsp/BiquadEQ.h"
#include "../dsp/EffectsChain.h"
#include "../dsp/MetronomeEngine.h"
#include "../dsp/TimePitchProcessor.h"
#include "../dsp/AudioAnalyzer.h"

namespace musicspeed {

struct StemMixState {
    bool enabled = true;
    bool muted = false;
    bool solo = false;
    float volume = 1.0f; // 0.0 .. 2.0
};

class OboeAudioEngine : public oboe::AudioStreamDataCallback,
                        public oboe::AudioStreamErrorCallback {
public:
    static constexpr int kMaxStems = 6;

    OboeAudioEngine();
    ~OboeAudioEngine() override;

    bool initStream(int preferredSampleRate = 44100, int framesPerBurst = 0);
    void closeStream();

    // Track & Stem PCM loading (interleaved stereo float @ sampleRate)
    void loadTrackPcm(const float* stereoPcm, int numFrames, int sampleRate);
    void clearTrack();

    void setStemModeEnabled(bool enabled);
    void loadStemPcm(int stemIndex, const float* stereoPcm, int numFrames);
    void clearStems();
    void setStemState(int stemIndex, bool enabled, bool muted, bool solo, float volume);

    // Transport
    void play();
    void pause();
    void stop();
    void seekToMs(double positionMs);
    bool isPlaying() const { return isPlaying_.load(); }
    double getPositionMs() const;
    double getDurationMs() const;
    bool consumeTrackFinished();

    // Time, Pitch, Rate, Formant, Reverse
    void setTimePitchParams(
        float tempoPercent,
        float pitchSemitones,
        bool linkTempoPitch,
        bool formantEnabled,
        bool formantAuto,
        float manualFormantSemitones
    );
    void setReverse(bool reverse);

    // A-B Loop
    void setLoopParams(bool enabled, double startMs, double endMs);

    // Equalizer
    void setEqEnabled(bool enabled);
    void setEqPreampDb(float preampDb);
    void setEqBandGainDb(int band, float gainDb);
    void setEqAllBandsDb(const float* gainsDb, int count);

    // Effects
    void setEffectsParams(const EffectsParams& params);

    // Metronome
    void setMetronomeParams(bool enabled, float bpm, float volume, int beatsPerBar, int soundType, int countInBars);
    void triggerMetronomeCountIn();
    int getMetronomeBeatIndex() const;

    // Analysis on loaded PCM
    AnalysisResult analyzeLoadedTrack();

    // Offline DSP render for export (returns interleaved stereo float)
    std::vector<float> renderOffline(double startMs, double endMs, int* outSampleRate);

    // Oboe callbacks
    oboe::DataCallbackResult onAudioReady(
        oboe::AudioStream* audioStream,
        void* audioData,
        int32_t numFrames
    ) override;

    void onErrorAfterClose(oboe::AudioStream* audioStream, oboe::Result error) override;

private:
    int readMixFrames(int64_t startFrame, float* dstStereo, int numFrames, bool reverse);
    void applyPendingParams();

    std::shared_ptr<oboe::AudioStream> stream_;
    int streamSampleRate_ = 44100;
    int sourceSampleRate_ = 44100;

    // Track data protected by dataMutex_ (audio callback uses try_to_lock)
    std::mutex dataMutex_;
    std::vector<float> trackBuffer_;
    int64_t totalFrames_ = 0;

    bool stemModeEnabled_ = false;
    std::array<std::vector<float>, kMaxStems> stemBuffers_;
    std::array<StemMixState, kMaxStems> stemStates_{};

    // Transport atomics
    std::atomic<bool> isPlaying_{false};
    std::atomic<bool> trackFinished_{false};
    std::atomic<int64_t> currentFrame_{0};
    std::atomic<bool> reverse_{false};
    std::atomic<bool> loopEnabled_{false};
    std::atomic<int64_t> loopStartFrame_{0};
    std::atomic<int64_t> loopEndFrame_{0};

    // DSP parameter staging protected by paramMutex_
    std::mutex paramMutex_;
    std::atomic<bool> paramsDirty_{true};
    float tempoRatio_ = 1.0f;
    float pitchSemitones_ = 0.0f;
    bool linkTempoPitch_ = false;
    bool formantEnabled_ = false;
    bool formantAuto_ = true;
    float manualFormantSemitones_ = 0.0f;

    bool eqEnabled_ = false;
    float eqPreampDb_ = 0.0f;
    std::array<float, BiquadEQ::kNumBands> eqBands_{};

    EffectsParams effectsParams_{};

    bool metroEnabled_ = false;
    float metroBpm_ = 120.0f;
    float metroVolume_ = 0.7f;
    int metroBeatsPerBar_ = 4;
    int metroSoundType_ = 0;
    int metroCountInBars_ = 0;

    // Audio-thread DSP instances
    TimePitchProcessor timePitch_;
    BiquadEQ eq_;
    EffectsChain effects_;
    MetronomeEngine metronome_;

    // Pre-allocated staging buffers for real-time callback
    static constexpr int kMaxStagingFrames = 4096;
    std::vector<float> rawReadBuf_;
    std::vector<float> processedBuf_;
};

} // namespace musicspeed
