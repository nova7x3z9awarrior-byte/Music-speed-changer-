#pragma once

#include <array>
#include <vector>

namespace musicspeed {

struct EffectsParams {
    // Gain & Stereo
    float preampDb = 0.0f;          // -24..+24
    float stereoBalance = 0.0f;     // -1.0 (L) .. +1.0 (R)
    bool monoOutput = false;
    bool stereoInvert = false;

    // Vocal Reducer
    bool vocalReducerEnabled = false;
    float vocalReducerStrength = 0.8f; // 0.0..1.0

    // Flanger
    bool flangerEnabled = false;
    float flangerRateHz = 0.4f;     // 0.05..5.0 Hz
    float flangerDepth = 0.6f;      // 0..1
    float flangerFeedback = 0.35f;  // 0..0.9
    float flangerMix = 0.45f;       // 0..1
    bool flangerBpmSync = false;

    // Echo / Delay
    bool echoEnabled = false;
    float echoDelayMs = 280.0f;     // 20..1500 ms
    float echoFeedback = 0.35f;     // 0..0.9
    float echoMix = 0.30f;          // 0..1
    bool echoBpmSync = false;
    int echoSyncDivision = 1;       // 0=1/2, 1=1/4, 2=dotted 1/8, 3=1/8, 4=1/16

    // Reverb (Freeverb topology)
    bool reverbEnabled = false;
    float reverbRoomSize = 0.55f;   // 0..1
    float reverbDamping = 0.45f;    // 0..1
    float reverbMix = 0.25f;        // 0..1

    // Compressor
    bool compressorEnabled = false;
    float compThresholdDb = -18.0f; // -40..0
    float compRatio = 4.0f;         // 1..20
    float compAttackMs = 10.0f;     // 1..100
    float compReleaseMs = 120.0f;   // 20..500
    float compMakeupDb = 3.0f;      // 0..24

    // Limiter
    bool limiterEnabled = true;
    float limiterCeilingDb = -0.3f; // -12..0

    // Track BPM for sync
    float currentBpm = 120.0f;
};

class EffectsChain {
public:
    void prepare(double sampleRate);
    void reset();
    void setParams(const EffectsParams& params);
    void processStereoInterleaved(float* buffer, int numFrames);

private:
    struct CombFilter {
        std::vector<float> buf;
        int pos = 0;
        float filterStore = 0.0f;
        void init(int size);
        void clear();
        inline float process(float input, float feedback, float damp1, float damp2);
    };

    struct AllpassFilter {
        std::vector<float> buf;
        int pos = 0;
        void init(int size);
        void clear();
        inline float process(float input);
    };

    double sampleRate_ = 44100.0;
    EffectsParams params_;

    // Vocal reducer bass-preserve lowpass state
    double vrLpL_ = 0.0, vrLpR_ = 0.0;

    // Flanger delay buffer & LFO phase
    std::vector<float> flangerBufL_, flangerBufR_;
    int flangerWritePos_ = 0;
    double flangerPhase_ = 0.0;

    // Echo delay buffer (up to 2.5 seconds)
    std::vector<float> echoBufL_, echoBufR_;
    int echoWritePos_ = 0;

    // Freeverb 8 combs + 4 allpasses per channel
    static constexpr int kNumCombs = 8;
    static constexpr int kNumAllpasses = 4;
    std::array<CombFilter, kNumCombs> combsL_, combsR_;
    std::array<AllpassFilter, kNumAllpasses> allpassL_, allpassR_;

    // Compressor & Limiter envelopes
    float compEnvelope_ = 0.0f;
    float limiterEnvelope_ = 0.0f;
};

} // namespace musicspeed
