#include "BiquadEQ.h"
#include "FftUtils.h"
#include <cmath>

namespace musicspeed {

void BiquadFilter::setPeaking(double sampleRate, double freqHz, double q, double gainDb) {
    const double sr = std::max(8000.0, sampleRate);
    const double fc = std::min(freqHz, sr * 0.45);
    const double A = std::pow(10.0, gainDb / 40.0);
    const double omega = 2.0 * 3.14159265358979323846 * fc / sr;
    const double sn = std::sin(omega);
    const double cs = std::cos(omega);
    const double alpha = sn / (2.0 * q);

    const double b0 = 1.0 + alpha * A;
    const double b1 = -2.0 * cs;
    const double b2 = 1.0 - alpha * A;
    const double a0 = 1.0 + alpha / A;
    const double a1 = -2.0 * cs;
    const double a2 = 1.0 - alpha / A;

    const double invA0 = 1.0 / a0;
    b0_ = b0 * invA0;
    b1_ = b1 * invA0;
    b2_ = b2 * invA0;
    a1_ = a1 * invA0;
    a2_ = a2 * invA0;
}

void BiquadFilter::setLowShelf(double sampleRate, double freqHz, double q, double gainDb) {
    const double sr = std::max(8000.0, sampleRate);
    const double fc = std::min(freqHz, sr * 0.45);
    const double A = std::pow(10.0, gainDb / 40.0);
    const double omega = 2.0 * 3.14159265358979323846 * fc / sr;
    const double sn = std::sin(omega);
    const double cs = std::cos(omega);
    const double alpha = sn / (2.0 * q);
    const double twoSqrtAAlpha = 2.0 * std::sqrt(A) * alpha;

    const double b0 = A * ((A + 1.0) - (A - 1.0) * cs + twoSqrtAAlpha);
    const double b1 = 2.0 * A * ((A - 1.0) - (A + 1.0) * cs);
    const double b2 = A * ((A + 1.0) - (A - 1.0) * cs - twoSqrtAAlpha);
    const double a0 = (A + 1.0) + (A - 1.0) * cs + twoSqrtAAlpha;
    const double a1 = -2.0 * ((A - 1.0) + (A + 1.0) * cs);
    const double a2 = (A + 1.0) + (A - 1.0) * cs - twoSqrtAAlpha;

    const double invA0 = 1.0 / a0;
    b0_ = b0 * invA0;
    b1_ = b1 * invA0;
    b2_ = b2 * invA0;
    a1_ = a1 * invA0;
    a2_ = a2 * invA0;
}

void BiquadFilter::setHighShelf(double sampleRate, double freqHz, double q, double gainDb) {
    const double sr = std::max(8000.0, sampleRate);
    const double fc = std::min(freqHz, sr * 0.45);
    const double A = std::pow(10.0, gainDb / 40.0);
    const double omega = 2.0 * 3.14159265358979323846 * fc / sr;
    const double sn = std::sin(omega);
    const double cs = std::cos(omega);
    const double alpha = sn / (2.0 * q);
    const double twoSqrtAAlpha = 2.0 * std::sqrt(A) * alpha;

    const double b0 = A * ((A + 1.0) + (A - 1.0) * cs + twoSqrtAAlpha);
    const double b1 = -2.0 * A * ((A - 1.0) + (A + 1.0) * cs);
    const double b2 = A * ((A + 1.0) + (A - 1.0) * cs - twoSqrtAAlpha);
    const double a0 = (A + 1.0) - (A - 1.0) * cs + twoSqrtAAlpha;
    const double a1 = 2.0 * ((A - 1.0) - (A + 1.0) * cs);
    const double a2 = (A + 1.0) - (A - 1.0) * cs - twoSqrtAAlpha;

    const double invA0 = 1.0 / a0;
    b0_ = b0 * invA0;
    b1_ = b1 * invA0;
    b2_ = b2 * invA0;
    a1_ = a1 * invA0;
    a2_ = a2 * invA0;
}

void BiquadFilter::reset() {
    z1L_ = z2L_ = z1R_ = z2R_ = 0.0;
}

void BiquadEQ::prepare(double sampleRate) {
    sampleRate_ = sampleRate;
    reset();
    updateCoefficients();
}

void BiquadEQ::setEnabled(bool enabled) {
    enabled_ = enabled;
}

void BiquadEQ::setPreampDb(float preampDb) {
    preampGain_ = dbToGain(clampf(preampDb, -24.0f, 24.0f));
}

void BiquadEQ::setBandGainDb(int bandIndex, float gainDb) {
    if (bandIndex < 0 || bandIndex >= kNumBands) return;
    bandGainsDb_[bandIndex] = clampf(gainDb, -15.0f, 15.0f);
    updateCoefficients();
}

void BiquadEQ::setAllBandsDb(const float* gainsDb, int count) {
    if (!gainsDb) return;
    const int n = std::min(count, kNumBands);
    for (int i = 0; i < n; ++i) {
        bandGainsDb_[i] = clampf(gainsDb[i], -15.0f, 15.0f);
    }
    updateCoefficients();
}

void BiquadEQ::reset() {
    for (auto& f : filters_) {
        f.reset();
    }
}

void BiquadEQ::updateCoefficients() {
    filters_[0].setLowShelf(sampleRate_, kBandFrequencies[0], 0.707, bandGainsDb_[0]);
    for (int i = 1; i < kNumBands - 1; ++i) {
        filters_[i].setPeaking(sampleRate_, kBandFrequencies[i], 1.41, bandGainsDb_[i]);
    }
    filters_[kNumBands - 1].setHighShelf(sampleRate_, kBandFrequencies[kNumBands - 1], 0.707, bandGainsDb_[kNumBands - 1]);
}

void BiquadEQ::processStereoInterleaved(float* buffer, int numFrames) {
    if (!enabled_ || !buffer || numFrames <= 0) return;

    for (int i = 0; i < numFrames; ++i) {
        float l = buffer[i * 2] * preampGain_;
        float r = buffer[i * 2 + 1] * preampGain_;

        for (int b = 0; b < kNumBands; ++b) {
            if (std::abs(bandGainsDb_[b]) > 0.01f) {
                filters_[b].processStereo(l, r);
            }
        }

        // Anti-clipping soft saturation safety stage
        buffer[i * 2] = clampf(std::tanh(l * 0.95f) / 0.95f, -1.0f, 1.0f);
        buffer[i * 2 + 1] = clampf(std::tanh(r * 0.95f) / 0.95f, -1.0f, 1.0f);
    }
}

} // namespace musicspeed
