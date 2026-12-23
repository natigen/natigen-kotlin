#import <Foundation/Foundation.h>
#import "KitTypes.h"

NS_ASSUME_NONNULL_BEGIN

@class KitEngine;

typedef NSInteger (^KitTransform)(NSInteger value);

@protocol KitDelegate <NSObject>
- (void)engine:(KitEngine *)engine didFinish:(NSString *)result;
@optional
- (BOOL)engineShouldStop:(KitEngine *)engine;
@end

@interface KitEngine : NSObject
@property (nullable, weak) id<KitDelegate> delegate;
@property (readonly) NSString *name;
@property (class, readonly) NSInteger liveCount;
- (instancetype)initWithName:(NSString *)name;
- (nullable NSString *)find:(nullable NSString *)key;
- (NSInteger)apply:(KitTransform)transform to:(NSInteger)value;
- (void)run:(void (^)(NSString *_Nullable result, NSError *_Nullable error))completion;
- (NSString *)newLabel NS_RETURNS_RETAINED;
- (long double)wide;
- (void)future API_AVAILABLE(macos(99.0));
@end

@interface NSString (KitAdditions)
- (NSString *)kitReversed;
@end

NSInteger KitSum(NSInteger count, NSInteger (^value)(NSInteger index));

NS_ASSUME_NONNULL_END
