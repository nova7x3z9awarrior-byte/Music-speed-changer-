#include "AudioAnalyzer.h"
#include "FftUtils.h"
#include <algorithm>
#include <array>
#include <cmath>
#include <complex>
#include <vector>

namespace musicspeed {

AnalysisResult AudioAnalyzer::analyze(const float* stereoPcm, int numFrames, int sampleRate) {
    AnalysisResult result;
    if (!stereoPcm || numFrames < sampleRate * 2 || sampleRate < 8000) {
        return result;
    }

    // Analyze up to 75 seconds from the middle/beginning of track for efficiency & accuracy
    const int maxAnalyzeFrames = std::min(numFrames, sampleRate * 75);
    const int startFrame = (numFrames > maxAnalyzeFrames) ? (numFrames - maxAnalyzeFrames) / 4 : 0;

    // 1. Convert window to mono
    std::vector<float> mono(maxAnalyzeFrames);
    for (int i = 0; i < maxAnalyzeFrames; ++i) {
        const int idx = (startFrame + i) * 2;
        mono[i] = 0.5f * (stereoPcm[idx] + stereoPcm[idx + 1]);
    }

    // 2. Spectral-flux onset envelope for BPM detection
    constexpr int kFftSize = 1024;
    constexpr int kHop = 512;
    const int numHops = std::max(0, (maxAnalyzeFrames - kFftSize) / kHop);
    if (numHops < 16) return result;

    std::vector<float> window(kFftSize);
    for (int i = 0; i < kFftSize; ++i) {
        window[i] = 0.5f * (1.0f - std::cos(kTwoPi * static_cast<float>(i) / static_cast<float>(kFftSize)));
    }

    std::vector<std::complex<float>> fftBuf(kFftSize);
    std::vector<float> prevMag(kFftSize / 2, 0.0f);
    std::vector<float> onset(numHops, 0.0f);

    // Also accumulate 12-bin chromagram & fine A4 tuning histogram across hops
    std::array<double, 12> chroma{};
    std::array<double, 21> centHistogram{}; // -50 to +50 cents in 5-cent bins

    const float binHz = static_cast<float>(sampleRate) / static_cast<float>(kFftSize);

    for (int h = 0; h < numHops; ++h) {
        const int base = h * kHop;
        for (int i = 0; i < kFftSize; ++i) {
            fftBuf[i] = std::complex<float>(mono[base + i] * window[i], 0.0f);
        }
        fftRadix2(fftBuf, false);

        float flux = 0.0f;
        for (int b = 1; b < kFftSize / 2; ++b) {
            const float mag = std::abs(fftBuf[b]);
            const float diff = mag - prevMag[b];
            if (diff > 0.0f) {
                flux += diff;
            }
            prevMag[b] = mag;

            // Accumulate chromagram every 4th hop to keep CPU low on mobile
            if ((h & 3) == 0) {
                const float freq = b * binHz;
                if (freq >= 65.0f && freq <= 2100.0f && mag > 1e-4f) {
                    const float midiFloat = 69.0f + 12.0f * std::log2(freq / 440.0f);
                    const int midiNearest = static_cast<int>(std::round(midiFloat));
                    const int pc = ((midiNearest % 12) + 12) % 12;
                    chroma[pc] += static_cast<double>(mag * mag);

                    const float cents = (midiFloat - static_cast<float>(midiNearest)) * 100.0f; // -50..+50
                    const int centBin = std::max(0, std::min(20, static_cast<int>(std::round((cents + 50.0f) / 5.0f))));
                    centHistogram[centBin] += static_cast<double>(mag * mag);
                }
            }
        }
        onset[h] = flux;
    }

    // Normalize onset signal (local mean subtraction + half-wave rectification)
    std::vector<float> onsetNorm(numHops, 0.0f);
    constexpr int kMeanRadius = 8;
    for (int h = 0; h < numHops; ++h) {
        float sum = 0.0f;
        int cnt = 0;
        for (int k = std::max(0, h - kMeanRadius); k <= std::min(numHops - 1, h + kMeanRadius); ++k) {
            sum += onset[k];
            ++cnt;
        }
        const float val = onset[h] - (sum / static_cast<float>(std::max(1, cnt)));
        onsetNorm[h] = std::max(0.0f, val);
    }

    // Autocorrelation over BPM range 60 .. 190
    const float hopRate = static_cast<float>(sampleRate) / static_cast<float>(kHop);
    const int minLag = std::max(4, static_cast<int>(std::floor(60.0f * hopRate / 195.0f)));
    const int maxLag = std::min(numHops / 2, static_cast<int>(std::ceil(60.0f * hopRate / 58.0f)));

    if (maxLag > minLag + 2) {
        double bestScore = 0.0;
        double secondScore = 0.0;
        double meanScore = 0.0;
        int bestLag = minLag;

        std::vector<double> scores(maxLag + 1, 0.0);
        for (int lag = minLag; lag <= maxLag; ++lag) {
            double ac = 0.0;
            const int limit = numHops - lag;
            for (int h = 0; h < limit; ++h) {
                ac += static_cast<double>(onsetNorm[h]) * onsetNorm[h + lag];
            }
            ac /= static_cast<double>(std::max(1, limit));

            // Mild tempo perceptual prior peaking around 115 BPM
            const double bpmCand = 60.0 * hopRate / static_cast<double>(lag);
            const double prior = std::exp(-0.5 * std::pow((std::log2(bpmCand / 115.0)) / 0.65, 2.0));
            const double weighted = ac * prior;
            scores[lag] = weighted;
            meanScore += weighted;

            if (weighted > bestScore) {
                bestScore = weighted;
                bestLag = lag;
            }
        }
        meanScore /= static_cast<double>(maxLag - minLag + 1);

        // Find parabolic peak refinement around bestLag
        double refinedLag = static_cast<double>(bestLag);
        if (bestLag > minLag && bestLag < maxLag) {
            const double y1 = scores[bestLag - 1];
            const double y2 = scores[bestLag];
            const double y3 = scores[bestLag + 1];
            const double denom = (y1 - 2.0 * y2 + y3);
            if (std::abs(denom) > 1e-12) {
                refinedLag += clampf(static_cast<float>(0.5 * (y1 - y3) / denom), -0.5f, 0.5f);
            }
        }

        // Check SNR / peak prominence for honest confidence reporting
        for (int lag = minLag; lag <= maxLag; ++lag) {
            if (std::abs(lag - bestLag) > 3 && scores[lag] > secondScore) {
                secondScore = scores[lag];
            }
        }

        const float detectedBpm = static_cast<float>(60.0 * hopRate / refinedLag);
        const double ratio = (meanScore > 1e-12) ? (bestScore / meanScore) : 0.0;
        const float conf = clampf(static_cast<float>((ratio - 1.15) / 2.2), 0.0f, 1.0f);

        result.bpm = std::round(detectedBpm * 10.0f) / 10.0f;
        result.bpmConfidence = conf;

        // Estimate beat phase offset (in seconds) within first beat period
        const int beatHops = std::max(1, bestLag);
        double bestPhaseScore = -1.0;
        int bestPhaseHop = 0;
        for (int p = 0; p < beatHops; ++p) {
            double s = 0.0;
            for (int h = p; h < numHops; h += beatHops) {
                s += onsetNorm[h];
            }
            if (s > bestPhaseScore) {
                bestPhaseScore = s;
                bestPhaseHop = p;
            }
        }
        result.beatOffsetSeconds = (static_cast<float>(startFrame) / static_cast<float>(sampleRate)) +
                                   (static_cast<float>(bestPhaseHop * kHop) / static_cast<float>(sampleRate));
    }

    // 3. Musical Key detection via Krumhansl-Schmuckler profiles
    static constexpr std::array<double, 12> kMajorProfile = {
        6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88
    };
    static constexpr std::array<double, 12> kMinorProfile = {
        6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17
    };

    double chromaSum = 0.0;
    for (double v : chroma) chromaSum += v;
    if (chromaSum > 1e-6) {
        double chromaMean = chromaSum / 12.0;

        auto correlate = [&](const std::array<double, 12>& profile, int shift) -> double {
            double pMean = 0.0;
            for (double v : profile) pMean += v;
            pMean /= 12.0;

            double num = 0.0, denA = 0.0, denB = 0.0;
            for (int i = 0; i < 12; ++i) {
                const double cVal = chroma[(i + shift) % 12] - chromaMean;
                const double pVal = profile[i] - pMean;
                num += cVal * pVal;
                denA += cVal * cVal;
                denB += pVal * pVal;
            }
            const double den = std::sqrt(denA * denB);
            return (den > 1e-12) ? (num / den) : 0.0;
        };

        double bestCorr = -1.0;
        double secondCorr = -1.0;
        int bestKey = 0;
        bool bestMinor = false;

        for (int k = 0; k < 12; ++k) {
            const double maj = correlate(kMajorProfile, k);
            if (maj > bestCorr) {
                secondCorr = bestCorr;
                bestCorr = maj;
                bestKey = k;
                bestMinor = false;
            } else if (maj > secondCorr) {
                secondCorr = maj;
            }

            const double min = correlate(kMinorProfile, k);
            if (min > bestCorr) {
                secondCorr = bestCorr;
                bestCorr = min;
                bestKey = k;
                bestMinor = true;
            } else if (min > secondCorr) {
                secondCorr = min;
            }
        }

        result.keyIndex = bestKey;
        result.isMinor = bestMinor;
        const double margin = std::max(0.0, bestCorr - secondCorr);
        result.keyConfidence = clampf(static_cast<float>(bestCorr * 0.65 + margin * 2.5), 0.0f, 1.0f);
    }

    // 4. A4 Tuning estimation
    int peakCentBin = 10;
    double peakCentEnergy = -1.0;
    for (int i = 0; i < 21; ++i) {
        if (centHistogram[i] > peakCentEnergy) {
            peakCentEnergy = centHistogram[i];
            peakCentBin = i;
        }
    }
    const float centDeviation = (static_cast<float>(peakCentBin) * 5.0f) - 50.0f;
    result.a4TuningHz = std::round(440.0f * std::pow(2.0f, centDeviation / 1200.0f) * 10.0f) / 10.0f;

    return result;
}

} // namespace musicspeed
