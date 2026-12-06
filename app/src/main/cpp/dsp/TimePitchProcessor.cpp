#include "TimePitchProcessor.h"
#include "FftUtils.h"
#include <algorithm>
#include <cmath>
#include <cstring>

namespace musicspeed {

void TimePitchProcessor::prepare(double sampleRate, int /*maxOutputFrames*/) {
    sampleRate_ = std::max(8000.0, sampleRate);

    inBuf_.assign(kInputBufferCapacity * 2, 0.0f);
    wsolaOut_.assign(kWsolaOutCapacity * 2, 0.0f);
    overlapAccum_.assign(kWsolaWindowFrames * 2, 0.0f);

    wsolaHann_.resize(kWsolaWindowFrames);
    for (int i = 0; i < kWsolaWindowFrames; ++i) {
        wsolaHann_[i] = 0.5f * (1.0f - std::cos(kTwoPi * static_cast<float>(i) / static_cast<float>(kWsolaWindowFrames)));
    }

    formantWindow_.resize(kFormantFftSize);
    for (int i = 0; i < kFormantFftSize; ++i) {
        formantWindow_[i] = 0.5f * (1.0f - std::cos(kTwoPi * static_cast<float>(i) / static_cast<float>(kFormantFftSize)));
    }
    formantInRingL_.assign(kFormantFftSize * 2, 0.0f);
    formantInRingR_.assign(kFormantFftSize * 2, 0.0f);
    formantOutRingL_.assign(kFormantFftSize * 2, 0.0f);
    formantOutRingR_.assign(kFormantFftSize * 2, 0.0f);
    fftWork_.assign(kFormantFftSize, std::complex<float>(0.0f, 0.0f));
    cepWork_.assign(kFormantFftSize, std::complex<float>(0.0f, 0.0f));
    envOrig_.assign(kFormantFftSize / 2 + 1, 1.0f);
    envWarped_.assign(kFormantFftSize / 2 + 1, 1.0f);

    reset();
}

void TimePitchProcessor::reset() {
    inAvailable_ = 0;
    wsolaReadPos_ = 0.0;
    wsolaOutAvailable_ = 0;
    resamplePhase_ = 0.0;
    formantRingPos_ = 0;
    formantHopCounter_ = 0;
    std::fill(inBuf_.begin(), inBuf_.end(), 0.0f);
    std::fill(wsolaOut_.begin(), wsolaOut_.end(), 0.0f);
    std::fill(overlapAccum_.begin(), overlapAccum_.end(), 0.0f);
    std::fill(formantInRingL_.begin(), formantInRingL_.end(), 0.0f);
    std::fill(formantInRingR_.begin(), formantInRingR_.end(), 0.0f);
    std::fill(formantOutRingL_.begin(), formantOutRingL_.end(), 0.0f);
    std::fill(formantOutRingR_.begin(), formantOutRingR_.end(), 0.0f);
}

void TimePitchProcessor::setParameters(
    float tempoRatio,
    float pitchSemitones,
    bool linkTempoPitch,
    bool formantEnabled,
    bool formantAuto,
    float manualFormantSemitones
) {
    tempoRatio_ = clampf(tempoRatio, 0.15f, 5.0f);
    pitchSemitones_ = clampf(pitchSemitones, -24.0f, 24.0f);
    linkTempoPitch_ = linkTempoPitch;
    formantEnabled_ = formantEnabled;
    formantAuto_ = formantAuto;
    manualFormantSemitones_ = clampf(manualFormantSemitones, -12.0f, 12.0f);
}

static inline float cubicHermite(float ym1, float y0, float y1, float y2, float t) {
    const float c0 = y0;
    const float c1 = 0.5f * (y1 - ym1);
    const float c2 = ym1 - 2.5f * y0 + 2.0f * y1 - 0.5f * y2;
    const float c3 = 0.5f * (y2 - ym1) + 1.5f * (y0 - y1);
    return ((c3 * t + c2) * t + c1) * t + c0;
}

void TimePitchProcessor::runWsolaStep() {
    const float pitchRatio = linkTempoPitch_ ? tempoRatio_ : std::pow(2.0f, pitchSemitones_ / 12.0f);
    // Input advance per synthesis hop:
    // If linkTempoPitch_, WSOLA is bypassed, so this is only called for independent tempo/pitch.
    const double wsolaRate = static_cast<double>(tempoRatio_) / static_cast<double>(pitchRatio);
    const double analysisHop = static_cast<double>(kWsolaSynthHop) * wsolaRate;

    const int basePos = static_cast<int>(std::floor(wsolaReadPos_));
    if (basePos + kWsolaWindowFrames + kWsolaSearchRadius >= inAvailable_) {
        return;
    }

    // Search best correlation offset around nominal analysis position against previous tail
    int bestOffset = 0;
    if (wsolaOutAvailable_ >= kWsolaSynthHop && basePos >= kWsolaSearchRadius) {
        double bestCorr = -1e18;
        const int corrLen = std::min(256, kWsolaSynthHop);
        // Step by 4 samples for fast low-CPU correlation on mobile devices
        for (int delta = -kWsolaSearchRadius; delta <= kWsolaSearchRadius; delta += 4) {
            const int cand = basePos + delta;
            if (cand < 0 || cand + kWsolaWindowFrames >= inAvailable_) continue;
            double dot = 0.0;
            double normA = 1e-9;
            double normB = 1e-9;
            for (int k = 0; k < corrLen; k += 2) {
                const float refL = overlapAccum_[k * 2];
                const float sigL = inBuf_[(cand + k) * 2];
                dot += static_cast<double>(refL) * sigL;
                normA += static_cast<double>(refL) * refL;
                normB += static_cast<double>(sigL) * sigL;
            }
            const double ncc = dot / std::sqrt(normA * normB);
            if (ncc > bestCorr) {
                bestCorr = ncc;
                bestOffset = delta;
            }
        }
    }

    const int srcStart = std::max(0, std::min(basePos + bestOffset, inAvailable_ - kWsolaWindowFrames));
    const int overlapFrames = kWsolaWindowFrames - kWsolaSynthHop;

    // Overlap-add into wsolaOut_ using overlapAccum_
    if (wsolaOutAvailable_ + kWsolaSynthHop >= kWsolaOutCapacity) {
        return;
    }

    // Write next kWsolaSynthHop output frames by blending overlap tail + new windowed head
    for (int i = 0; i < kWsolaSynthHop; ++i) {
        const float w = wsolaHann_[i];
        const float inL = inBuf_[(srcStart + i) * 2];
        const float inR = inBuf_[(srcStart + i) * 2 + 1];
        const float outL = overlapAccum_[i * 2] + inL * w;
        const float outR = overlapAccum_[i * 2 + 1] + inR * w;
        wsolaOut_[(wsolaOutAvailable_ + i) * 2] = outL;
        wsolaOut_[(wsolaOutAvailable_ + i) * 2 + 1] = outR;
    }
    wsolaOutAvailable_ += kWsolaSynthHop;

    // Update overlapAccum_ with shifted tail + remaining window of current grain
    for (int i = 0; i < overlapFrames; ++i) {
        const float w = wsolaHann_[i + kWsolaSynthHop];
        const float tailL = (i + kWsolaSynthHop < kWsolaWindowFrames) ? overlapAccum_[(i + kWsolaSynthHop) * 2] : 0.0f;
        const float tailR = (i + kWsolaSynthHop < kWsolaWindowFrames) ? overlapAccum_[(i + kWsolaSynthHop) * 2 + 1] : 0.0f;
        const float inL = inBuf_[(srcStart + i + kWsolaSynthHop) * 2];
        const float inR = inBuf_[(srcStart + i + kWsolaSynthHop) * 2 + 1];
        overlapAccum_[i * 2] = tailL + inL * w;
        overlapAccum_[i * 2 + 1] = tailR + inR * w;
    }
    for (int i = overlapFrames; i < kWsolaWindowFrames; ++i) {
        overlapAccum_[i * 2] = 0.0f;
        overlapAccum_[i * 2 + 1] = 0.0f;
    }

    wsolaReadPos_ += analysisHop;

    // Compact consumed input frames when past half buffer
    const int safeKeep = static_cast<int>(std::floor(wsolaReadPos_)) - kWsolaSearchRadius - 64;
    if (safeKeep > 4096 && safeKeep < inAvailable_) {
        const int remain = inAvailable_ - safeKeep;
        std::memmove(inBuf_.data(), inBuf_.data() + safeKeep * 2, remain * 2 * sizeof(float));
        inAvailable_ = remain;
        wsolaReadPos_ -= safeKeep;
    }
}

int TimePitchProcessor::processChunk(
    const float* inputStereo,
    int inputFramesAvailable,
    float* outputStereo,
    int maxOutputFrames,
    int* outInputFramesConsumed
) {
    if (!inputStereo || !outputStereo || maxOutputFrames <= 0) {
        if (outInputFramesConsumed) *outInputFramesConsumed = 0;
        return 0;
    }

    // Pure Rate Mode (vinyl link) or Unity bypass
    if (linkTempoPitch_ || (std::abs(tempoRatio_ - 1.0f) < 0.002f && std::abs(pitchSemitones_) < 0.01f)) {
        const float rate = linkTempoPitch_ ? tempoRatio_ : 1.0f;
        if (std::abs(rate - 1.0f) < 0.002f && !formantEnabled_) {
            const int frames = std::min(inputFramesAvailable, maxOutputFrames);
            std::memcpy(outputStereo, inputStereo, frames * 2 * sizeof(float));
            if (outInputFramesConsumed) *outInputFramesConsumed = frames;
            return frames;
        }

        double pos = resamplePhase_;
        int produced = 0;
        while (produced < maxOutputFrames && static_cast<int>(pos) + 2 < inputFramesAvailable) {
            const int idx = static_cast<int>(pos);
            const float frac = static_cast<float>(pos - idx);
            const int im1 = std::max(0, idx - 1);
            const int i0 = idx;
            const int i1 = std::min(inputFramesAvailable - 1, idx + 1);
            const int i2 = std::min(inputFramesAvailable - 1, idx + 2);

            outputStereo[produced * 2] = cubicHermite(
                inputStereo[im1 * 2], inputStereo[i0 * 2], inputStereo[i1 * 2], inputStereo[i2 * 2], frac);
            outputStereo[produced * 2 + 1] = cubicHermite(
                inputStereo[im1 * 2 + 1], inputStereo[i0 * 2 + 1], inputStereo[i1 * 2 + 1], inputStereo[i2 * 2 + 1], frac);

            pos += rate;
            ++produced;
        }
        const int consumed = std::min(inputFramesAvailable, static_cast<int>(std::floor(pos)));
        resamplePhase_ = pos - consumed;
        if (outInputFramesConsumed) *outInputFramesConsumed = consumed;

        if (formantEnabled_ && produced > 0) {
            const float formantSemis = formantAuto_ ? -pitchSemitones_ : manualFormantSemitones_;
            const float formantRatio = clampf(std::pow(2.0f, formantSemis / 12.0f), 0.35f, 2.8f);
            if (std::abs(formantRatio - 1.0f) > 0.02f) {
                applyFormantStft(outputStereo, produced, formantRatio);
            }
        }
        return produced;
    }

    // Independent Tempo + Pitch via WSOLA + Cubic Hermite Resampler
    const int spaceLeft = kInputBufferCapacity - inAvailable_;
    const int toCopy = std::min(spaceLeft, inputFramesAvailable);
    if (toCopy > 0) {
        std::memcpy(inBuf_.data() + inAvailable_ * 2, inputStereo, toCopy * 2 * sizeof(float));
        inAvailable_ += toCopy;
    }
    if (outInputFramesConsumed) *outInputFramesConsumed = toCopy;

    const float pitchRatio = std::pow(2.0f, pitchSemitones_ / 12.0f);
    const int neededWsola = static_cast<int>(std::ceil(maxOutputFrames * pitchRatio)) + 8;

    int guard = 0;
    while (wsolaOutAvailable_ < neededWsola && guard < 64) {
        const int prevOut = wsolaOutAvailable_;
        runWsolaStep();
        if (wsolaOutAvailable_ == prevOut) break;
        ++guard;
    }

    // Resample from wsolaOut_ at pitchRatio
    double pos = resamplePhase_;
    int produced = 0;
    while (produced < maxOutputFrames && static_cast<int>(pos) + 2 < wsolaOutAvailable_) {
        const int idx = static_cast<int>(pos);
        const float frac = static_cast<float>(pos - idx);
        const int im1 = std::max(0, idx - 1);
        const int i0 = idx;
        const int i1 = std::min(wsolaOutAvailable_ - 1, idx + 1);
        const int i2 = std::min(wsolaOutAvailable_ - 1, idx + 2);

        outputStereo[produced * 2] = cubicHermite(
            wsolaOut_[im1 * 2], wsolaOut_[i0 * 2], wsolaOut_[i1 * 2], wsolaOut_[i2 * 2], frac);
        outputStereo[produced * 2 + 1] = cubicHermite(
            wsolaOut_[im1 * 2 + 1], wsolaOut_[i0 * 2 + 1], wsolaOut_[i1 * 2 + 1], wsolaOut_[i2 * 2 + 1], frac);

        pos += pitchRatio;
        ++produced;
    }

    const int wsolaConsumed = std::min(wsolaOutAvailable_, static_cast<int>(std::floor(pos)));
    if (wsolaConsumed > 0) {
        const int remain = wsolaOutAvailable_ - wsolaConsumed;
        if (remain > 0) {
            std::memmove(wsolaOut_.data(), wsolaOut_.data() + wsolaConsumed * 2, remain * 2 * sizeof(float));
        }
        wsolaOutAvailable_ = remain;
    }
    resamplePhase_ = pos - wsolaConsumed;

    if (formantEnabled_ && produced > 0) {
        const float formantSemis = formantAuto_ ? -pitchSemitones_ : manualFormantSemitones_;
        const float formantRatio = clampf(std::pow(2.0f, formantSemis / 12.0f), 0.35f, 2.8f);
        if (std::abs(formantRatio - 1.0f) > 0.02f) {
            applyFormantStft(outputStereo, produced, formantRatio);
        }
    }

    return produced;
}

void TimePitchProcessor::applyFormantStft(float* stereoBuffer, int numFrames, float formantRatio) {
    for (int i = 0; i < numFrames; ++i) {
        formantInRingL_[formantRingPos_] = stereoBuffer[i * 2];
        formantInRingR_[formantRingPos_] = stereoBuffer[i * 2 + 1];

        // Read accumulated OLA output (normalized by 1.0 for 50% Hann overlap)
        stereoBuffer[i * 2] = clampf(formantOutRingL_[formantRingPos_], -1.0f, 1.0f);
        stereoBuffer[i * 2 + 1] = clampf(formantOutRingR_[formantRingPos_], -1.0f, 1.0f);
        formantOutRingL_[formantRingPos_] = 0.0f;
        formantOutRingR_[formantRingPos_] = 0.0f;

        formantRingPos_ = (formantRingPos_ + 1) % kFormantFftSize;
        ++formantHopCounter_;

        if (formantHopCounter_ >= kFormantHop) {
            formantHopCounter_ = 0;
            processFormantFrame(0, formantRatio);
            processFormantFrame(1, formantRatio);
        }
    }
}

void TimePitchProcessor::processFormantFrame(int channel, float formantRatio) {
    const auto& inRing = (channel == 0) ? formantInRingL_ : formantInRingR_;
    auto& outRing = (channel == 0) ? formantOutRingL_ : formantOutRingR_;

    const int n = kFormantFftSize;
    const int half = n / 2;

    for (int k = 0; k < n; ++k) {
        const int idx = (formantRingPos_ + k) % n;
        fftWork_[k] = std::complex<float>(inRing[idx] * formantWindow_[k], 0.0f);
    }

    fftRadix2(fftWork_, false);

    // Log magnitude spectrum for cepstral liftering
    for (int k = 0; k < n; ++k) {
        const float mag = std::abs(fftWork_[k]) + 1e-6f;
        cepWork_[k] = std::complex<float>(std::log(mag), 0.0f);
    }
    fftRadix2(cepWork_, true);

    // Low-quefrency liftering (spectral envelope extraction)
    const int lifterCutoff = 28;
    for (int k = lifterCutoff + 1; k < n - lifterCutoff; ++k) {
        cepWork_[k] = std::complex<float>(0.0f, 0.0f);
    }
    cepWork_[lifterCutoff] *= 0.5f;
    cepWork_[n - lifterCutoff] *= 0.5f;

    fftRadix2(cepWork_, false);

    for (int k = 0; k <= half; ++k) {
        envOrig_[k] = std::exp(clampf(cepWork_[k].real(), -12.0f, 12.0f));
    }

    // Warp spectral envelope along frequency axis by formantRatio
    for (int k = 0; k <= half; ++k) {
        const float srcBin = static_cast<float>(k) / formantRatio;
        const int b0 = clampf(static_cast<float>(std::floor(srcBin)), 0.0f, static_cast<float>(half));
        const int b1 = std::min(half, b0 + 1);
        const float frac = clampf(srcBin - b0, 0.0f, 1.0f);
        envWarped_[k] = envOrig_[b0] * (1.0f - frac) + envOrig_[b1] * frac;
    }

    // Transfer envelope while preserving fine harmonic phase
    for (int k = 1; k < half; ++k) {
        const float gain = clampf(envWarped_[k] / (envOrig_[k] + 1e-6f), 0.25f, 4.0f);
        fftWork_[k] *= gain;
        fftWork_[n - k] *= gain;
    }

    fftRadix2(fftWork_, true);

    for (int k = 0; k < n; ++k) {
        const int idx = (formantRingPos_ + k) % n;
        outRing[idx] += fftWork_[k].real() * formantWindow_[k];
    }
}

} // namespace musicspeed
