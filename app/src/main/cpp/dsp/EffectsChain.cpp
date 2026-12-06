#include "EffectsChain.h"
#include "FftUtils.h"
#include <algorithm>
#include <cmath>

namespace musicspeed {

void EffectsChain::CombFilter::init(int size) {
    buf.assign(std::max(1, size), 0.0f);
    pos = 0;
    filterStore = 0.0f;
}

void EffectsChain::CombFilter::clear() {
    std::fill(buf.begin(), buf.end(), 0.0f);
    pos = 0;
    filterStore = 0.0f;
}

float EffectsChain::CombFilter::process(float input, float feedback, float damp1, float damp2) {
    const float output = buf[pos];
    filterStore = (output * damp2) + (filterStore * damp1);
    buf[pos] = input + (filterStore * feedback);
    if (++pos >= static_cast<int>(buf.size())) pos = 0;
    return output;
}

void EffectsChain::AllpassFilter::init(int size) {
    buf.assign(std::max(1, size), 0.0f);
    pos = 0;
}

void EffectsChain::AllpassFilter::clear() {
    std::fill(buf.begin(), buf.end(), 0.0f);
    pos = 0;
}

float EffectsChain::AllpassFilter::process(float input) {
    const float bufOut = buf[pos];
    const float output = -input + bufOut;
    buf[pos] = input + (bufOut * 0.5f);
    if (++pos >= static_cast<int>(buf.size())) pos = 0;
    return output;
}

void EffectsChain::prepare(double sampleRate) {
    sampleRate_ = std::max(8000.0, sampleRate);

    const int flangerMax = static_cast<int>(sampleRate_ * 0.05) + 64; // 50ms
    flangerBufL_.assign(flangerMax, 0.0f);
    flangerBufR_.assign(flangerMax, 0.0f);

    const int echoMax = static_cast<int>(sampleRate_ * 2.5) + 64; // 2.5s
    echoBufL_.assign(echoMax, 0.0f);
    echoBufR_.assign(echoMax, 0.0f);

    const double scale = sampleRate_ / 44100.0;
    static constexpr int combTunings[kNumCombs] = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
    static constexpr int allpassTunings[kNumAllpasses] = {556, 441, 341, 225};
    constexpr int stereoSpread = 23;

    for (int i = 0; i < kNumCombs; ++i) {
        combsL_[i].init(static_cast<int>(combTunings[i] * scale));
        combsR_[i].init(static_cast<int>((combTunings[i] + stereoSpread) * scale));
    }
    for (int i = 0; i < kNumAllpasses; ++i) {
        allpassL_[i].init(static_cast<int>(allpassTunings[i] * scale));
        allpassR_[i].init(static_cast<int>((allpassTunings[i] + stereoSpread) * scale));
    }

    reset();
}

void EffectsChain::reset() {
    vrLpL_ = vrLpR_ = 0.0;
    std::fill(flangerBufL_.begin(), flangerBufL_.end(), 0.0f);
    std::fill(flangerBufR_.begin(), flangerBufR_.end(), 0.0f);
    flangerWritePos_ = 0;
    flangerPhase_ = 0.0;

    std::fill(echoBufL_.begin(), echoBufL_.end(), 0.0f);
    std::fill(echoBufR_.begin(), echoBufR_.end(), 0.0f);
    echoWritePos_ = 0;

    for (auto& c : combsL_) c.clear();
    for (auto& c : combsR_) c.clear();
    for (auto& a : allpassL_) a.clear();
    for (auto& a : allpassR_) a.clear();

    compEnvelope_ = 0.0f;
    limiterEnvelope_ = 0.0f;
}

void EffectsChain::setParams(const EffectsParams& params) {
    params_ = params;
}

void EffectsChain::processStereoInterleaved(float* buffer, int numFrames) {
    if (!buffer || numFrames <= 0) return;

    const float preampGain = dbToGain(clampf(params_.preampDb, -24.0f, 24.0f));
    const float bal = clampf(params_.stereoBalance, -1.0f, 1.0f);
    const float gainL = (bal > 0.0f) ? (1.0f - bal) : 1.0f;
    const float gainR = (bal < 0.0f) ? (1.0f + bal) : 1.0f;

    // Vocal reducer 150Hz lowpass coefficient to preserve bass punch
    const float vrCutoffCoeff = static_cast<float>(1.0 - std::exp(-kTwoPi * 150.0 / sampleRate_));

    // Flanger setup
    const float bpm = clampf(params_.currentBpm, 30.0f, 300.0f);
    const float effectiveFlangerRate = params_.flangerBpmSync ? (bpm / 240.0f) : clampf(params_.flangerRateHz, 0.05f, 5.0f);
    const double flangerPhaseInc = kTwoPi * effectiveFlangerRate / sampleRate_;
    const int flangerBufSize = static_cast<int>(flangerBufL_.size());
    const float flangerBaseDelaySamples = static_cast<float>(sampleRate_ * 0.0015); // 1.5 ms
    const float flangerSweepSamples = static_cast<float>(sampleRate_ * 0.0055) * clampf(params_.flangerDepth, 0.0f, 1.0f);

    // Echo setup
    const int echoBufSize = static_cast<int>(echoBufL_.size());
    float effectiveEchoMs = clampf(params_.echoDelayMs, 20.0f, 2000.0f);
    if (params_.echoBpmSync) {
        const float quarterMs = 60000.0f / bpm;
        switch (params_.echoSyncDivision) {
            case 0: effectiveEchoMs = quarterMs * 2.0f; break;   // 1/2
            case 1: effectiveEchoMs = quarterMs; break;          // 1/4
            case 2: effectiveEchoMs = quarterMs * 0.75f; break;  // dotted 1/8
            case 3: effectiveEchoMs = quarterMs * 0.5f; break;   // 1/8
            default: effectiveEchoMs = quarterMs * 0.25f; break; // 1/16
        }
        effectiveEchoMs = clampf(effectiveEchoMs, 20.0f, 2400.0f);
    }
    const int echoDelaySamples = std::min(echoBufSize - 2, std::max(1, static_cast<int>(effectiveEchoMs * 0.001 * sampleRate_)));

    // Reverb setup
    const float roomFeedback = clampf(params_.reverbRoomSize, 0.0f, 1.0f) * 0.28f + 0.70f;
    const float damp1 = clampf(params_.reverbDamping, 0.0f, 1.0f) * 0.4f;
    const float damp2 = 1.0f - damp1;
    const float reverbWet = clampf(params_.reverbMix, 0.0f, 1.0f);

    // Compressor setup
    const float compAttackCoeff = std::exp(-1.0f / (static_cast<float>(sampleRate_) * clampf(params_.compAttackMs, 1.0f, 100.0f) * 0.001f));
    const float compReleaseCoeff = std::exp(-1.0f / (static_cast<float>(sampleRate_) * clampf(params_.compReleaseMs, 20.0f, 500.0f) * 0.001f));
    const float compMakeup = dbToGain(clampf(params_.compMakeupDb, 0.0f, 24.0f));
    const float compRatio = std::max(1.0f, params_.compRatio);

    // Limiter setup
    const float limCeiling = dbToGain(clampf(params_.limiterCeilingDb, -12.0f, 0.0f));
    const float limReleaseCoeff = std::exp(-1.0f / (static_cast<float>(sampleRate_) * 0.05f));

    for (int i = 0; i < numFrames; ++i) {
        float l = buffer[i * 2] * preampGain;
        float r = buffer[i * 2 + 1] * preampGain;

        // 1. Stereo Invert (swap L/R)
        if (params_.stereoInvert) {
            std::swap(l, r);
        }

        // 2. Vocal Reducer (center-channel subtraction preserving sub-bass)
        if (params_.vocalReducerEnabled) {
            vrLpL_ += vrCutoffCoeff * (l - vrLpL_);
            vrLpR_ += vrCutoffCoeff * (r - vrLpR_);
            const float highL = l - static_cast<float>(vrLpL_);
            const float highR = r - static_cast<float>(vrLpR_);
            const float side = (highL - highR) * 0.5f;
            const float strength = clampf(params_.vocalReducerStrength, 0.0f, 1.0f);
            const float reducedL = static_cast<float>(vrLpL_) + highL * (1.0f - strength) + side * strength * 1.4f;
            const float reducedR = static_cast<float>(vrLpR_) + highR * (1.0f - strength) - side * strength * 1.4f;
            l = reducedL;
            r = reducedR;
        }

        // 3. Mono Output
        if (params_.monoOutput) {
            const float mono = 0.5f * (l + r);
            l = mono;
            r = mono;
        }

        // 4. Stereo Balance
        l *= gainL;
        r *= gainR;

        // 5. Flanger
        if (params_.flangerEnabled && flangerBufSize > 4) {
            const float lfo = 0.5f * (1.0f + static_cast<float>(std::sin(flangerPhase_)));
            const float delaySamples = flangerBaseDelaySamples + lfo * flangerSweepSamples;
            float readPos = static_cast<float>(flangerWritePos_) - delaySamples;
            if (readPos < 0.0f) readPos += flangerBufSize;
            const int idx0 = static_cast<int>(readPos) % flangerBufSize;
            const int idx1 = (idx0 + 1) % flangerBufSize;
            const float frac = readPos - std::floor(readPos);

            const float delL = flangerBufL_[idx0] * (1.0f - frac) + flangerBufL_[idx1] * frac;
            const float delR = flangerBufR_[idx0] * (1.0f - frac) + flangerBufR_[idx1] * frac;

            const float fb = clampf(params_.flangerFeedback, 0.0f, 0.9f);
            flangerBufL_[flangerWritePos_] = l + delL * fb;
            flangerBufR_[flangerWritePos_] = r + delR * fb;

            const float mix = clampf(params_.flangerMix, 0.0f, 1.0f);
            l = l * (1.0f - mix * 0.5f) + delL * mix;
            r = r * (1.0f - mix * 0.5f) + delR * mix;

            flangerWritePos_ = (flangerWritePos_ + 1) % flangerBufSize;
            flangerPhase_ += flangerPhaseInc;
            if (flangerPhase_ >= kTwoPi) flangerPhase_ -= kTwoPi;
        }

        // 6. Echo / Delay
        if (params_.echoEnabled && echoBufSize > 4) {
            const int readIdx = (echoWritePos_ - echoDelaySamples + echoBufSize) % echoBufSize;
            const float delL = echoBufL_[readIdx];
            const float delR = echoBufR_[readIdx];
            const float fb = clampf(params_.echoFeedback, 0.0f, 0.9f);
            echoBufL_[echoWritePos_] = clampf(l + delL * fb, -2.0f, 2.0f);
            echoBufR_[echoWritePos_] = clampf(r + delR * fb, -2.0f, 2.0f);

            const float mix = clampf(params_.echoMix, 0.0f, 1.0f);
            l = l + delL * mix;
            r = r + delR * mix;

            echoWritePos_ = (echoWritePos_ + 1) % echoBufSize;
        }

        // 7. Reverb (Freeverb)
        if (params_.reverbEnabled) {
            const float monoIn = (l + r) * 0.015f;
            float outL = 0.0f;
            float outR = 0.0f;
            for (int c = 0; c < kNumCombs; ++c) {
                outL += combsL_[c].process(monoIn, roomFeedback, damp1, damp2);
                outR += combsR_[c].process(monoIn, roomFeedback, damp1, damp2);
            }
            for (int a = 0; a < kNumAllpasses; ++a) {
                outL = allpassL_[a].process(outL);
                outR = allpassR_[a].process(outR);
            }
            l = l * (1.0f - reverbWet * 0.35f) + outL * reverbWet;
            r = r * (1.0f - reverbWet * 0.35f) + outR * reverbWet;
        }

        // 8. Compressor
        if (params_.compressorEnabled) {
            const float peak = std::max(std::abs(l), std::abs(r));
            const float coeff = (peak > compEnvelope_) ? compAttackCoeff : compReleaseCoeff;
            compEnvelope_ = coeff * compEnvelope_ + (1.0f - coeff) * peak;

            const float envDb = 20.0f * std::log10(compEnvelope_ + 1e-6f);
            float gainDb = 0.0f;
            if (envDb > params_.compThresholdDb) {
                const float over = envDb - params_.compThresholdDb;
                gainDb = over * (1.0f / compRatio - 1.0f);
            }
            const float gain = dbToGain(gainDb) * compMakeup;
            l *= gain;
            r *= gain;
        }

        // 9. Limiter
        if (params_.limiterEnabled) {
            const float peak = std::max(std::abs(l), std::abs(r));
            if (peak > limiterEnvelope_) {
                limiterEnvelope_ = peak; // Instant attack
            } else {
                limiterEnvelope_ = limReleaseCoeff * limiterEnvelope_ + (1.0f - limReleaseCoeff) * peak;
            }
            if (limiterEnvelope_ > limCeiling) {
                const float g = limCeiling / (limiterEnvelope_ + 1e-6f);
                l *= g;
                r *= g;
            }
            l = clampf(l, -limCeiling, limCeiling);
            r = clampf(r, -limCeiling, limCeiling);
        } else {
            l = softClip(l);
            r = softClip(r);
        }

        buffer[i * 2] = l;
        buffer[i * 2 + 1] = r;
    }
}

} // namespace musicspeed
