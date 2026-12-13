#pragma once

#include <cstdint>
#include <string>

namespace clashdev {

/// Round half up for a >= 0, basis points (10000 = 1.00x). SPEC §17.2.
inline int64_t mul_bp(int64_t a, int64_t bp) {
    return (a * bp + 5000) / 10000;
}

/// Round half up for a >= 0, b > 0. SPEC §17.2.
inline int64_t div_rnd(int64_t a, int64_t b) {
    return (2 * a + b) / (2 * b);
}

/// Ceiling division for a >= 0, b > 0. SPEC §17.2.
inline int64_t ceil_div(int64_t a, int64_t b) {
    if (a <= 0) {
        return 0;
    }
    return (a + b - 1) / b;
}

inline int64_t sqr(int64_t v) {
    return v * v;
}

/// Deterministic integer square root. SPEC §17.2.
inline uint32_t isqrt64(uint64_t n) {
    uint64_t r = 0;
    uint64_t bit = 1ULL << 62;
    while (bit > n) {
        bit >>= 2;
    }
    while (bit != 0) {
        if (n >= r + bit) {
            n -= r + bit;
            r = (r >> 1) + bit;
        } else {
            r >>= 1;
        }
        bit >>= 2;
    }
    return static_cast<uint32_t>(r);
}

/// Deterministic SplitMix64 RNG. SPEC §17.5.
struct Rng {
    uint64_t s = 0;

    uint64_t next() {
        uint64_t z = (s += 0x9E3779B97F4A7C15ULL);
        z = (z ^ (z >> 30)) * 0xBF58476D1CE4E5B9ULL;
        z = (z ^ (z >> 27)) * 0x94D049BB133111EBULL;
        return z ^ (z >> 31);
    }

    uint32_t range(uint32_t n) {
        if (n == 0) {
            return 0;
        }
        return static_cast<uint32_t>(((next() >> 32) * static_cast<uint64_t>(n)) >> 32);
    }
};

inline uint64_t hash64(uint64_t x) {
    Rng r{x};
    return r.next();
}

/// Pure-integer decimal string parser implementing llround(x * scale). SPEC §17.7.
inline bool parseDecimalScaled(const std::string& text, int64_t scale, int64_t& out) {
    if (text.empty() || scale <= 0) {
        return false;
    }
    size_t i = 0;
    const size_t n = text.size();
    while (i < n && (text[i] == ' ' || text[i] == '\t' || text[i] == '\r' || text[i] == '\n')) {
        ++i;
    }
    if (i >= n) {
        return false;
    }

    bool neg = false;
    if (text[i] == '-') {
        neg = true;
        ++i;
    } else if (text[i] == '+') {
        ++i;
    }

    bool sawDigit = false;
    uint64_t mantissa = 0;
    int64_t fracDigits = 0;
    bool inFrac = false;
    int64_t extraDropped = 0;
    bool stickyNonZero = false;

    for (; i < n; ++i) {
        const char c = text[i];
        if (c >= '0' && c <= '9') {
            sawDigit = true;
            const uint64_t d = static_cast<uint64_t>(c - '0');
            if (mantissa <= 10000000000000ULL) {
                mantissa = mantissa * 10ULL + d;
                if (inFrac) {
                    ++fracDigits;
                }
            } else {
                if (!inFrac) {
                    ++extraDropped;
                }
                if (d != 0) {
                    stickyNonZero = true;
                }
            }
        } else if (c == '.' && !inFrac) {
            inFrac = true;
        } else if (c == 'e' || c == 'E') {
            ++i;
            break;
        } else {
            return false;
        }
    }
    if (!sawDigit) {
        return false;
    }

    int64_t exp10 = extraDropped;
    if (i < n) {
        bool expNeg = false;
        if (text[i] == '-') {
            expNeg = true;
            ++i;
        } else if (text[i] == '+') {
            ++i;
        }
        if (i >= n) {
            return false;
        }
        int64_t expVal = 0;
        for (; i < n; ++i) {
            const char c = text[i];
            if (c < '0' || c > '9') {
                return false;
            }
            expVal = expVal * 10 + (c - '0');
            if (expVal > 100) {
                return false;
            }
        }
        exp10 += expNeg ? -expVal : expVal;
    }

    int64_t p = exp10 - fracDigits;
    const uint64_t uScale = static_cast<uint64_t>(scale);
    if (mantissa > UINT64_MAX / uScale) {
        return false;
    }
    uint64_t num = mantissa * uScale;

    while (p > 0) {
        if (num > UINT64_MAX / 10ULL) {
            return false;
        }
        num *= 10ULL;
        --p;
    }

    if (p < 0) {
        int64_t steps = -p;
        while (steps > 1) {
            if ((num % 10ULL) != 0ULL) {
                stickyNonZero = true;
            }
            num /= 10ULL;
            --steps;
        }
        const uint64_t rem = num % 10ULL;
        num /= 10ULL;
        if (rem > 5ULL || (rem == 5ULL && stickyNonZero) || (rem == 5ULL)) {
            ++num;
        }
    }

    if (num > static_cast<uint64_t>(INT64_MAX)) {
        return false;
    }
    out = neg ? -static_cast<int64_t>(num) : static_cast<int64_t>(num);
    return true;
}

}  // namespace clashdev
