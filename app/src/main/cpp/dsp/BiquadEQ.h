#pragma once

#include <array>

namespace musicspeed {

class BiquadFilter {
public:
    void setPeaking(double sampleRate, double freqHz, double q, double gainDb);
    void setLowShelf(double sampleRate, double freqHz, double q, double gainDb);
    void setHighShelf(double sampleRate, double freqHz, double q, double gainDb);
    void reset();

    inline void processStereo(float& left, float& right) {
        double outL = b0_ * left + z1L_;
        z1L_ = b1_ * left - a1_ * outL + z2L_;
        z2L_ = b2_ * left - a2_ * outL;
        left = static_cast<float>(outL);

        double outR = b0_ * right + z1R_;
        z1R_ = b1_ * right - a1_ * outR + z2R_;
        z2R_ = b2_ * right - a2_ * outR;
        right = static_cast<float>(outR);
    }

private:
    double b0_ = 1.0, b1_ = 0.0, b2_ = 0.0;
    double a1_ = 0.0, a2_ = 0.0;
    double z1L_ = 0.0, z2L_ = 0.0;
    double z1R_ = 0.0, z2R_ = 0.0;
};

class BiquadEQ {
public:
    static constexpr int kNumBands = 8;
    static constexpr std::array<double, kNumBands> kBandFrequencies = {
        60.0, 170.0, 310.0, 600.0, 1000.0, 3000.0, 6000.0, 12000.0
    };

    void prepare(double sampleRate);
    void setEnabled(bool enabled);
    void setPreampDb(float preampDb);
    void setBandGainDb(int bandIndex, float gainDb);
    void setAllBandsDb(const float* gainsDb, int count);
    void reset();

    void processStereoInterleaved(float* buffer, int numFrames);

private:
    void updateCoefficients();

    double sampleRate_ = 44100.0;
    bool enabled_ = false;
    float preampGain_ = 1.0f;
    std::array<float, kNumBands> bandGainsDb_{};
    std::array<BiquadFilter, kNumBands> filters_{};
};

} // namespace musicspeed
