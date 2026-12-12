// SPDX-License-Identifier: GPL-3.0-or-later
// Debugging: NSURLSession inside the booted system as Sileo downloads (Evander: a download
// task of a default session, the request's timeoutInterval 5 s), with the time of each phase
// from the task's metrics. A launchd job runs it as mobile once the Home Screen is up.
#import <Foundation/Foundation.h>
#include <stdarg.h>
#include <unistd.h>

static FILE* out;

static void say(NSString* fmt, ...) {
  va_list ap;
  va_start(ap, fmt);
  NSString* s = [[NSString alloc] initWithFormat:fmt arguments:ap];
  va_end(ap);
  fprintf(out, "urlfetch: %s\n", s.UTF8String);
  fflush(out);
  NSLog(@"urlfetch: %@", s);
}

static double ms(NSDate* a, NSDate* b) { return a && b ? [b timeIntervalSinceDate:a] * 1000 : -1; }

@interface Watcher : NSObject <NSURLSessionDownloadDelegate>
@property(strong) dispatch_semaphore_t done;
@property(strong) NSURLSessionTaskMetrics* metrics;
@property(strong) NSError* error;
@property NSInteger status;
@property long long bytes;
@end

@implementation Watcher
- (void)URLSession:(NSURLSession*)s downloadTask:(NSURLSessionDownloadTask*)t didFinishDownloadingToURL:(NSURL*)loc {
  self.bytes = (long long)[[[NSFileManager defaultManager] attributesOfItemAtPath:loc.path error:nil] fileSize];
  self.status = [(NSHTTPURLResponse*)t.response statusCode];
}
- (void)URLSession:(NSURLSession*)s task:(NSURLSessionTask*)t didFinishCollectingMetrics:(NSURLSessionTaskMetrics*)m {
  self.metrics = m;
}
- (void)URLSession:(NSURLSession*)s task:(NSURLSessionTask*)t didCompleteWithError:(NSError*)e {
  self.error = e;
  dispatch_semaphore_signal(self.done);
}
@end

static void fetch(NSString* tag, NSURL* url, double timeout) {
  Watcher* w = [Watcher new];
  w.done = dispatch_semaphore_create(0);
  NSURLSessionConfiguration* c = NSURLSessionConfiguration.defaultSessionConfiguration;
  c.timeoutIntervalForRequest = 30;
  NSURLSession* s = [NSURLSession sessionWithConfiguration:c delegate:w delegateQueue:[NSOperationQueue new]];
  NSMutableURLRequest* r = [NSMutableURLRequest requestWithURL:url
                                                   cachePolicy:NSURLRequestReloadIgnoringLocalCacheData
                                               timeoutInterval:timeout];
  [r setValue:@"Sileo/2.5.1 CoreFoundation/4000 Darwin/25.0.0" forHTTPHeaderField:@"User-Agent"];
  NSDate* t0 = [NSDate date];
  [[s downloadTaskWithRequest:r] resume];
  long late = dispatch_semaphore_wait(w.done, dispatch_time(DISPATCH_TIME_NOW, (int64_t)((timeout + 90) * NSEC_PER_SEC)));
  say(@"%@ %@ (timeout %.0f s): %@ after %.0f ms, status %ld, %lld bytes, error %ld %@", tag, url.host, timeout,
      late ? @"NO END" : @"ended", ms(t0, [NSDate date]), (long)w.status, w.bytes, (long)w.error.code,
      w.error.localizedDescription);
  for (NSURLSessionTaskTransactionMetrics* m in w.metrics.transactionMetrics) {
    say(@"  fetch +%.0f, dns %.0f, connect %.0f (tls %.0f), request->response %.0f, body %.0f ms; reused %d %@ %@ -> %@:%@",
        ms(t0, m.fetchStartDate), ms(m.domainLookupStartDate, m.domainLookupEndDate),
        ms(m.connectStartDate, m.connectEndDate), ms(m.secureConnectionStartDate, m.secureConnectionEndDate),
        ms(m.requestStartDate, m.responseStartDate), ms(m.responseStartDate, m.responseEndDate), m.reusedConnection,
        m.networkProtocolName, m.localAddress, m.remoteAddress, m.remotePort);
  }
  [s finishTasksAndInvalidate];
}

int main(int argc, char** argv) {
  @autoreleasepool {
    const char* path = getenv("URLFETCH_OUT") ?: "/private/var/mobile/urlfetch.txt";
    out = fopen(path, "a") ?: stdout;
    say(@"uid %d, waiting for the Home Screen", getuid());
    for (int i = 0; i < 900 && access("/private/var/idroid/home-ready", F_OK) != 0; ++i) sleep(1);
    sleep(20);
    say(@"start");
    for (int i = 1; i < argc; ++i) {
      NSURL* u = [NSURL URLWithString:@(argv[i])];
      fetch(@"cold, as Sileo", u, 5);
      fetch(@"cold, long", u, 60);
      fetch(@"again, as Sileo", u, 5);
    }
    say(@"done");
  }
  return 0;
}
