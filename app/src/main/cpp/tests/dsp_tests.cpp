#include <cassert>
#include <cmath>
#include <iostream>
#include <vector>
#include "../dsp/BiquadEQ.h"
#include "../dsp/EffectsChain.h"
#include "../dsp/TimePitchProcessor.h"
#include "../dsp/AudioAnalyzer.h"

using namespace musicspeed;

static std::vector<float> generateSineStereo(double freqHz, int sampleRate, int frames) {
    std::vector<float> pcm(frames * 2);
    for (int i = 0; i < frames; ++i) {
        float s = 0.5f * std::sin(2.0f * 3.14159265f * static_cast<float>(freqHz) * i / sampleRate);
        pcm[i * 2] = s;
        pcm[i * 2 + 1] = s;
    }
    return pcm;
}

int main() {
    constexpr int kSr = 44100;
    auto sine = generateSineStereo(440.0, kSr, kSr * 2);

    // 1. Test TimePitchProcessor across all speed presets (15%..500%)
    const float tempos[] = {0.15f, 0.25f, 0.50f, 0.75f, 1.0f, 1.25f, 1.50f, 2.0f, 3.0f, 5.0f};
    for (float t : tempos) {
        TimePitchProcessor proc;
        proc.prepare(kSr, 1024);
        proc.setParameters(t, 0.0f, false, false, true, 0.0f);
        std::vector<float> out(2048);
        int consumed = 0;
        int produced = proc.processChunk(sine.data(), 8192, out.data(), 1024, &consumed);
        assert(produced > 0);
        for (int i = 0; i < produced * 2; ++i) assert(std::isfinite(out[i]));
    }

    // 2. Test Pitch shifting (-24..+24 semitones) + Rate mode + Formant
    const float pitches[] = {-24.0f, -12.0f, -1.0f, 0.0f, 1.0f, 12.0f, 24.0f, 0.5f};
    for (float p : pitches) {
        TimePitchProcessor proc;
        proc.prepare(kSr, 1024);
        proc.setParameters(1.0f, p, false, true, true, 0.0f);
        std::vector<float> out(2048);
        int consumed = 0;
        int produced = proc.processChunk(sine.data(), 16384, out.data(), 1024, &consumed);
        assert(produced > 0);
        for (int i = 0; i < produced * 2; ++i) assert(std::isfinite(out[i]));
    }

    // 3. Test 8-band EQ + EffectsChain
    BiquadEQ eq;
    eq.prepare(kSr);
    eq.setEnabled(true);
    float gains[8] = {6.0f, 3.0f, 0.0f, -2.0f, 1.0f, 4.0f, 2.0f, -1.0f};
    eq.setAllBandsDb(gains, 8);
    auto fxBuf = generateSineStereo(440.0, kSr, 2048);
    eq.processStereoInterleaved(fxBuf.data(), 2048);
    for (float v : fxBuf) assert(std::abs(v) <= 1.01f);

    EffectsChain fx;
    fx.prepare(kSr);
    EffectsParams ep;
    ep.reverbEnabled = true;
    ep.echoEnabled = true;
    ep.echoBpmSync = true;
    ep.flangerEnabled = true;
    ep.compressorEnabled = true;
    ep.limiterEnabled = true;
    fx.setParams(ep);
    fx.processStereoInterleaved(fxBuf.data(), 2048);
    for (float v : fxBuf) assert(std::abs(v) <= 1.01f);

    // 4. Test AudioAnalyzer key detection on A4=440Hz
    auto res = AudioAnalyzer::analyze(sine.data(), kSr * 2, kSr);
    assert(res.a4TuningHz > 430.0f && res.a4TuningHz < 450.0f);

    std::cout << "All C++17 DSP tests passed!" << std::endl;
    return 0;
}
