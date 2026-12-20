// SPDX-License-Identifier: GPL-3.0-or-later

package main

import "testing"

// The app passes every device's build (Device.java): each must name one of its firmwares.
func TestFirmwareForAppBuilds(t *testing.T) {
	for _, c := range []struct{ device, build string }{
		{phoneDevice, "24B156"}, {phoneDevice, "23A5260n"}, {"Watch7,1", "24S118"},
		{macDevice, "26B131"}, {"iPad14,1", "24B156"}, {giosDevice, "21G101"},
	} {
		f, err := firmwareFor(c.device, c.build)
		if err != nil {
			t.Errorf("%s %s: %v", c.device, c.build, err)
		} else if f.build != c.build {
			t.Errorf("%s %s: got firmware %q", c.device, c.build, f.build)
		}
	}
}
