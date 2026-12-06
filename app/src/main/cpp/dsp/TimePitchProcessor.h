#pragma once

#include <complex>
#include <vector>

namespace musicspeed {

// Real-time C++17 WSOLA Time-Stretcher + Cubic Hermite Resampler + Cepstral Formant Processor.
// All work buffers are pre-allocated in prepare() for glitch-free audio thread execution.
class TimePitchProcessor {
public:
    void prepare(double sampleRate, int maxOutputFrames);
    void reset();

    void setParameters(
        float tempoRatio,          // 0.15 .. 5.0
        float pitchSemitones,      // -24.0 .. +24.0
        bool linkTempoPitch,       // true = vinyl Rate mode
        bool formantEnabled,
        bool formantAuto,
        float manualFormantSemitones // -12.0 .. +12.0
    );

    // Pulls input frames via callback `readInput(float* stereoDst, int numFrames)` -> returns frames read.
    // Produces exactly `numOutputFrames` stereo interleaved frames (zero-padded if source ends).
    template <typename ReadInputFn>
    void process(float* outputStereo, int numOutputFrames, ReadInputFn&& readInput);

    // Direct helper processing from a flat source buffer (used by engine & offline export)
    int processChunk(
        const float* inputStereo,
        int inputFramesAvailable,
        float* outputStereo,
        int maxOutputFrames,
        int* outInputFramesConsumed
    );

private:
    static constexpr int kWsolaWindowFrames = 2048;  // ~46ms at 44.1kHz
    static constexpr int kWsolaSynthHop = 512;       // 75% overlap for smooth speech/music
    static constexpr int kWsolaSearchRadius = 384;   // +/- ~8.7ms search radius
    static constexpr int kInputBufferCapacity = 32768;
    static constexpr int kWsolaOutCapacity = 16384;
    static constexpr int kFormantFftSize = 1024;
    static constexpr int kFormantHop = 512;

    void runWsolaStep();
    void ensureWsolaOutput(int neededFrames);
    void applyFormantStft(float* stereoBuffer, int numFrames, float formantRatio);
    void processFormantFrame(int channel, float formantRatio);

    double sampleRate_ = 44100.0;
    float tempoRatio_ = 1.0f;
    float pitchSemitones_ = 0.0f;
    bool linkTempoPitch_ = false;
    bool formantEnabled_ = false;
    bool formantAuto_ = true;
    float manualFormantSemitones_ = 0.0f;

    // Input staging buffer (stereo interleaved)
    std::vector<float> inBuf_;
    int inAvailable_ = 0;
    double wsolaReadPos_ = 0.0;

    // WSOLA overlap-add staging buffer (stereo interleaved)
    std::vector<float> wsolaOut_;
    int wsolaOutAvailable_ = 0;
    double resamplePhase_ = 0.0;

    // Precomputed Hann window for WSOLA
    std::vector<float> wsolaHann_;
    std::vector<float> overlapAccum_;

    // Preallocated formant STFT buffers (L and R)
    std::vector<float> formantWindow_;
    std::vector<float> formantInRingL_, formantInRingR_;
    std::vector<float> formantOutRingL_, formantOutRingR_;
    int formantRingPos_ = 0;
    int formantHopCounter_ = 0;
    std::vector<std::complex<float>> fftWork_;
    std::vector<std::complex<float>> cepWork_;
    std::vector<float> envOrig_;
    std::vector<float> envWarped_;
};

} // namespace musicspeed
