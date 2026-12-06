#pragma once

#include <cstdint>

namespace musicspeed {

enum class ClickSoundType {
    WOODBLOCK = 0,
    DIGITAL_BEEP = 1,
    RIMSHOT = 2,
    HIHAT = 3
};

class MetronomeEngine {
public:
    void prepare(double sampleRate);
    void reset();

    void setEnabled(bool enabled);
    void setBpm(float bpm);
    void setVolume(float volume); // 0.0 .. 1.0
    void setTimeSignature(int beatsPerBar); // 2, 3, 4, 5, 6, 7
    void setClickSound(int soundType);
    void setCountInBars(int bars);
    void triggerCountIn();

    int getCurrentBeatIndex() const { return currentBeatInBar_; }
    bool isInCountIn() const { return remainingCountInBeats_ > 0; }

    // Mixes metronome click directly into stereo interleaved buffer
    void processAndMix(float* stereoBuffer, int numFrames);

private:
    void triggerClick(bool accented);

    double sampleRate_ = 44100.0;
    bool enabled_ = false;
    float bpm_ = 120.0f;
    float volume_ = 0.7f;
    int beatsPerBar_ = 4;
    ClickSoundType soundType_ = ClickSoundType::WOODBLOCK;
    int countInBars_ = 0;

    double sampleCounter_ = 0.0;
    int currentBeatInBar_ = 0;
    int remainingCountInBeats_ = 0;

    // Click synthesis envelope
    int clickSamplesRemaining_ = 0;
    int clickTotalSamples_ = 0;
    double clickPhase_ = 0.0;
    double clickFreq_ = 1000.0;
    bool clickAccented_ = false;
    uint32_t noiseSeed_ = 2463534242u;
};

} // namespace musicspeed
