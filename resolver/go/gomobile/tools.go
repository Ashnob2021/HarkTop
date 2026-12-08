//go:build tools

// Pins golang.org/x/mobile/bind and the noizdns/mobile package into this
// module's graph so `gomobile bind noizdns/mobile` resolves them.
package tools

import (
	_ "golang.org/x/mobile/bind"
	_ "noizdns/mobile"
)
