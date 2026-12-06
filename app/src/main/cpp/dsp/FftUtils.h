#pragma once

#include <algorithm>
#include <cmath>
#include <complex>
#include <vector>

namespace musicspeed {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(hi, v));
}

inline float dbToGain(float db) {
    return std::pow(10.0f, db / 20.0f);
}

inline float softClip(float x) {
    if (x > 1.0f) return 1.0f - std::exp(-(x - 1.0f)) * 0.15f;
    if (x < -1.0f) return -1.0f + std::exp(-(-x - 1.0f)) * 0.15f;
    return x;
}

// Fast iterative radix-2 Cooley-Tukey in-place FFT (N must be power of 2).
inline void fftRadix2(std::vector<std::complex<float>>& buf, bool inverse) {
    const size_t n = buf.size();
    if (n <= 1) return;

    // Bit-reversal permutation
    size_t j = 0;
    for (size_t i = 1; i < n; ++i) {
        size_t bit = n >> 1;
        for (; j & bit; bit >>= 1) {
            j ^= bit;
        }
        j ^= bit;
        if (i < j) std::swap(buf[i], buf[j]);
    }

    for (size_t len = 2; len <= n; len <<= 1) {
        const float angle = (inverse ? 2.0f : -2.0f) * kPi / static_cast<float>(len);
        const std::complex<float> wlen(std::cos(angle), std::sin(angle));
        for (size_t i = 0; i < n; i += len) {
            std::complex<float> w(1.0f, 0.0f);
            const size_t half = len >> 1;
            for (size_t k = 0; k < half; ++k) {
                const std::complex<float> u = buf[i + k];
                const std::complex<float> v = buf[i + k + half] * w;
                buf[i + k] = u + v;
                buf[i + k + half] = u - v;
                w *= wlen;
            }
        }
    }

    if (inverse) {
        const float invN = 1.0f / static_cast<float>(n);
        for (auto& c : buf) c *= invN;
    }
}

} // namespace musicspeed
