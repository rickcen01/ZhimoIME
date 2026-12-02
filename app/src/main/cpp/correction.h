#pragma once
#include "sime.h"
#include <vector>

// Each terminal stores readings backed by Sime's immutable mapped dictionary.
class KeyboardEngine final : public sime::Sime {
public:
    using sime::Sime::Sime;
    void prepareCorrections();
    std::vector<sime::DecodeResult> corrections(const std::string& input, bool numeric,
            const std::string& locked, const std::vector<sime::TokenID>& context) const;
private:
    struct Node {
        int child = 0, sibling = 0, first = -1; char key = 0;
        unsigned char maxTail = 0;  // Longest remaining spelling under this prefix (at most 48 keys).
    };
    struct Reading { sime::TokenID token; const char* units; float prior; int next; };
    struct Index {
        std::vector<Node> nodes{Node{}};
        std::vector<Reading> readings;
        int child(int parent, char key) const;
        void add(sime::TokenID id, const char* units, float prior, bool numeric);
    };
    Index letters_, digits_;
};
