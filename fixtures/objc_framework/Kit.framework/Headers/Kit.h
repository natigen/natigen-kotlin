// Self-contained, so the case also runs where there is no Apple SDK.
#import <Kit/KitTypes.h>

#pragma clang assume_nonnull begin

@class KitEngine;

typedef long (^KitTransform)(long value);

@protocol KitDelegate <NSObject>
- (void)engine:(KitEngine *)engine didFinish:(NSString *)result;
@optional
- (BOOL)engineShouldStop:(KitEngine *)engine;
@property (readonly) long priority;
@end

@interface KitEngine<Item> : NSObject <NSCopying>
@property (nullable, weak) id<KitDelegate> delegate;
@property (class, readonly) KitEngine *shared;
@property (getter=isRunning) BOOL running;
@property long double precise;
- (instancetype)initWithName:(NSString *)name;
- (instancetype)init __attribute__((unavailable));
- (nullable NSString *)find:(nullable Item)key error:(NSError *_Nullable *_Nullable)error;
- (void)run:(void (^)(NSString *_Nullable result, NSError *_Nullable error))completion;
- (long)apply:(KitTransform)transform to:(long)value;
- (void)log:(NSString *)format, ...;
- (void)perform:(SEL)selector on:(Class)type;
- (NSString *)makeName __attribute__((ns_returns_retained));
+ (void)reset;
- (long double)wide;
- (void)widePointer:(long double *)value;
- (KitFloat4)row;
- (KitFloat3)triple;
- (KitFloat2)pair;
- (void)current __attribute__((availability(macos, introduced = 11.0)));
- (void)future __attribute__((availability(macos, introduced = 14.2)));
- (void)old __attribute__((availability(macos, introduced = 10.0, deprecated = 11.0)));
- (void)gone __attribute__((availability(macos, unavailable)));
@end

@interface KitEngine (Extras)
- (void)extra;
@end

@interface NSString (KitAdditions)
- (NSString *)kitReversed;
@end

__attribute__((availability(macos, introduced = 15.0)))
@interface KitLater : NSObject
- (void)later __attribute__((availability(macos, introduced = 15.0)));
@end

extern NSString *const KitErrorDomain;
void KitRun(void (^block)(int));
void KitNew(void) __attribute__((availability(macos, introduced = 13.0)));
void KitWide(long double value);

#pragma clang assume_nonnull end
