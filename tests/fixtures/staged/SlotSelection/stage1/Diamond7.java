// A diamond lattice 12 levels deep over L7 and R7: every path from C7 to the top passes
// through every level, so the conflict message's order depends on the walk over shared
// superinterfaces. javac's own checks grow exponentially with the depth.
interface D0a extends L7, R7 {}
interface D0b extends L7, R7 {}
interface D1a extends D0a, D0b {}
interface D1b extends D0a, D0b {}
interface D2a extends D1a, D1b {}
interface D2b extends D1a, D1b {}
interface D3a extends D2a, D2b {}
interface D3b extends D2a, D2b {}
interface D4a extends D3a, D3b {}
interface D4b extends D3a, D3b {}
interface D5a extends D4a, D4b {}
interface D5b extends D4a, D4b {}
interface D6a extends D5a, D5b {}
interface D6b extends D5a, D5b {}
interface D7a extends D6a, D6b {}
interface D7b extends D6a, D6b {}
interface D8a extends D7a, D7b {}
interface D8b extends D7a, D7b {}
interface D9a extends D8a, D8b {}
interface D9b extends D8a, D8b {}
interface D10a extends D9a, D9b {}
interface D10b extends D9a, D9b {}
interface D11a extends D10a, D10b {}
interface D11b extends D10a, D10b {}
interface D12a extends D11a, D11b {}
interface D12b extends D11a, D11b {}
class C7 implements D12a {}
