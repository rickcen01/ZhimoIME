// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <string_view>

namespace sime::typing {
// Cost for one to three consistent pronunciation differences, with every
// typed key accounted for by full syllables of the supplied reading.
// Zero means either an exact spelling or no supported alignment.
float FuzzyCost(std::string_view typed, std::string_view segmented_reading);
}
