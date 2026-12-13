// SPDX-License-Identifier: GPL-3.0-or-later
// Debugging: what MobileGestalt answers for the fuse state DeviceIdentity decides hactivation
// from, and what DeviceIdentity decides. Run as a guest program: ikernel --root R /mgquery.
#import <Foundation/Foundation.h>
#import <objc/message.h>
#include <dlfcn.h>

int main(void) {
  @autoreleasepool {
    void* mg = dlopen("/usr/lib/libMobileGestalt.dylib", RTLD_NOW);
    CFTypeRef (*copy)(CFStringRef, CFDictionaryRef) = mg ? dlsym(mg, "MGCopyAnswer") : NULL;
    if (!copy) { fprintf(stderr, "mgquery: no MGCopyAnswer\n"); return 1; }
    NSArray* keys = @[ @"CertificateProductionStatus", @"EffectiveProductionStatusAp", @"CertificateSecurityMode",
                       @"EffectiveSecurityModeAp", @"EffectiveProductionStatusSEP", @"EffectiveSecurityModeSEP",
                       @"ShouldHactivate", @"ProductType", @"HardwarePlatform", @"ChipID", @"BoardId",
                       @"ArtworkDeviceSubType", @"DeviceCornerRadius", @"main-screen-width", @"main-screen-height",
                       @"main-screen-scale" ];
    for (NSString* k in keys) {
      id v = (__bridge_transfer id)copy((__bridge CFStringRef)k, NULL);
      fprintf(stderr, "mgquery: %s = %s (%s)\n", k.UTF8String, v ? [v description].UTF8String : "nil",
              v ? NSStringFromClass([v class]).UTF8String : "-");
    }
    dlopen("/System/Library/PrivateFrameworks/DeviceIdentity.framework/DeviceIdentity", RTLD_NOW);
    Class c = NSClassFromString(@"DeviceTypeDeviceIdentity");
    id d = c ? ((id (*)(id, SEL))objc_msgSend)(c, sel_registerName("sharedInstance")) : nil;
    const char* sels[] = {"should_hactivate", "is_prodfused_demoted", "is_devfused_undemoted"};
    for (int i = 0; i < 3 && d; ++i)
      fprintf(stderr, "mgquery: DeviceIdentity %s = %d\n", sels[i],
              ((BOOL (*)(id, SEL))objc_msgSend)(d, sel_registerName(sels[i])));
    if (!d) fprintf(stderr, "mgquery: no DeviceTypeDeviceIdentity\n");
  }
  return 0;
}
