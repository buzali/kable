#import <Foundation/Foundation.h>
#import <pthread.h>
#import <unistd.h>
#import <stdatomic.h>

static __weak id g_weak;
static _Atomic long g_loads;

static void *stress_loader(void *arg) {
    for (;;) { @autoreleasepool { id o = g_weak; if (o) atomic_fetch_add(&g_loads, 1); } }
    return NULL;
}
static void *stress_watchdog(void *arg) {
    sleep((unsigned)(long)arg);
    fprintf(stderr, "STRESS-RESULT: DEADLOCK (loads=%ld)\n", atomic_load(&g_loads));
    char cmd[128]; snprintf(cmd, sizeof cmd, "sample %d 1 -mayDie -file /tmp/stress-sample.txt >/dev/null 2>&1", getpid());
    system(cmd);
    _exit(42);
    return NULL;
}
void stressStart(id target, int threads, int timeoutSeconds) {
    g_weak = target;
    pthread_t t;
    pthread_create(&t, NULL, stress_watchdog, (void *)(long)timeoutSeconds);
    for (int i = 0; i < threads; i++) pthread_create(&t, NULL, stress_loader, NULL);
}
void stressPass(void) {
    fprintf(stderr, "STRESS-RESULT: PASS (loads=%ld)\n", atomic_load(&g_loads));
    _exit(0);
}

@interface KableStressSlowInit : NSObject
+ (int)touch;
@end
@implementation KableStressSlowInit
// Mirrors a system class doing weak reference work in `+initialize`.
+ (void)initialize {
    NSDate *end = [NSDate dateWithTimeIntervalSinceNow:8];
    while ([end timeIntervalSinceNow] > 0) @autoreleasepool {
        NSMutableArray *objects = [NSMutableArray array];
        for (int i = 0; i < 512; i++) { NSObject *o = [NSObject new]; __weak id w = o; [objects addObject:o]; (void)w; }
    }
}
+ (int)touch { return 1; }
@end
