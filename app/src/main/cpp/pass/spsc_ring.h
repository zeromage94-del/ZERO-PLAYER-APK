/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

// spsc_ring.h

// the queue between one writer and one realtime reader. the reader never locks, waits or allocates, and a flush from the
// writer's side can't race it: only the reader ever moves the read index

#pragma once

#include <algorithm>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <vector>

namespace pass {

class SpscRing {
public:
    // call before the reader starts; sizes are in bytes and capacity is a whole number of frames
    void allocate(size_t capacity, size_t frame) {
        frameBytes = frame;
        // one frame always stays free, so a full queue and an empty one don't look the same
        bytes.assign(capacity + frame, 0);
    }

    size_t capacity() const { return bytes.empty() ? 0 : bytes.size() - frameBytes; }

    // writer: takes as many whole frames as fit and says how many bytes that was
    size_t write(const uint8_t *data, size_t length) {
        size_t size = bytes.size();
        if (size == 0) return 0;
        size_t end = writeIndex.load(std::memory_order_relaxed);
        size_t start = readIndex.load(std::memory_order_acquire);
        size_t room = (start + size - end - frameBytes) % size;
        size_t take = std::min(length, room) / frameBytes * frameBytes;
        size_t first = std::min(take, size - end);
        memcpy(bytes.data() + end, data, first);
        memcpy(bytes.data(), data + first, take - first);
        writeIndex.store((end + take) % size, std::memory_order_release);
        return take;
    }

    // writer: everything queued so far is dropped, and played() starts again from zero at once
    void flush() {
        epoch++;
        uint64_t mark = (static_cast<uint64_t>(epoch) << 32) | static_cast<uint32_t>(writeIndex.load(std::memory_order_relaxed));
        flushMark.store(mark, std::memory_order_release);
    }

    // writer: frames read since the last flush
    uint64_t played() const {
        uint64_t seen = playedMark.load(std::memory_order_acquire);
        return (seen >> kFrameBits) == (epoch & kEpochMask) ? seen & kFrameMask : 0;
    }

    // reader: fills out with up to length bytes, whole frames only; the caller adds silence for the rest
    size_t read(uint8_t *out, size_t length, bool playing) {
        size_t size = bytes.size();
        if (size == 0) return 0;
        // the write index is loaded before the flush mark: if it already covers audio written after a flush, that flush is visible too
        size_t end = writeIndex.load(std::memory_order_acquire);
        uint64_t mark = flushMark.load(std::memory_order_acquire);
        uint32_t current = static_cast<uint32_t>(mark >> 32);
        if (current != readerEpoch) {
            // end may be older than this flush, so nothing is read until the next call
            readerEpoch = current;
            readerFrames = 0;
            readIndex.store(static_cast<size_t>(mark & 0xffffffffu), std::memory_order_release);
            publish();
            return 0;
        }
        if (!playing) return 0;
        size_t start = readIndex.load(std::memory_order_relaxed);
        size_t take = std::min(length, (end + size - start) % size) / frameBytes * frameBytes;
        size_t first = std::min(take, size - start);
        memcpy(out, bytes.data() + start, first);
        memcpy(out + first, bytes.data(), take - first);
        readIndex.store((start + take) % size, std::memory_order_release);
        readerFrames += take / frameBytes;
        publish();
        return take;
    }

private:
    static constexpr int kFrameBits = 48;
    static constexpr uint64_t kFrameMask = (1ull << kFrameBits) - 1;
    static constexpr uint32_t kEpochMask = 0xffff;

    void publish() {
        playedMark.store((static_cast<uint64_t>(readerEpoch & kEpochMask) << kFrameBits) | (readerFrames & kFrameMask), std::memory_order_release);
    }

    std::vector<uint8_t> bytes;
    size_t frameBytes = 1;

    std::atomic<size_t> writeIndex{0};
    std::atomic<size_t> readIndex{0};
    // which flush this is, and where the queue starts after it
    std::atomic<uint64_t> flushMark{0};
    // which flush the reader is on, and the frames it read since
    std::atomic<uint64_t> playedMark{0};

    uint32_t epoch = 0;         // writer's
    uint32_t readerEpoch = 0;   // reader's
    uint64_t readerFrames = 0;  // reader's

    static_assert(std::atomic<size_t>::is_always_lock_free, "the audio thread may not lock");
    static_assert(std::atomic<uint64_t>::is_always_lock_free, "the audio thread may not lock");
};

}  // namespace pass
