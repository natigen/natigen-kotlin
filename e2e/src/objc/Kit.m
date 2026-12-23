#import <Kit/Kit.h>
#import <stdatomic.h>

static atomic_long liveCount;

@implementation KitEngine
+ (NSInteger)liveCount { return liveCount; }

- (instancetype)initWithName:(NSString *)name {
    if ((self = [super init])) {
        _name = [name copy];
        liveCount++;
    }
    return self;
}

- (void)dealloc { liveCount--; }

- (NSString *)find:(NSString *)key { return [key isEqualToString:self.name] ? key : nil; }

- (NSInteger)apply:(KitTransform)transform to:(NSInteger)value { return transform(value); }

- (void)run:(void (^)(NSString *, NSError *))completion {
    id<KitDelegate> delegate = self.delegate;
    if ([delegate respondsToSelector:@selector(engineShouldStop:)] && [delegate engineShouldStop:self]) {
        completion(nil, [NSError errorWithDomain:@"Kit" code:7 userInfo:nil]);
        return;
    }
    [delegate engine:self didFinish:self.name];
    completion(self.name, nil);
}

- (NSString *)newLabel { return [self.name stringByAppendingString:@"!"]; }
- (long double)wide { return 1; }
- (void)future {}
@end

@implementation NSString (KitAdditions)
- (NSString *)kitReversed {
    NSMutableString *result = [NSMutableString string];
    for (NSUInteger i = self.length; i > 0; i--) [result appendFormat:@"%C", [self characterAtIndex:i - 1]];
    return result;
}
@end

NSInteger KitSum(NSInteger count, NSInteger (^value)(NSInteger)) {
    NSInteger sum = 0;
    for (NSInteger i = 0; i < count; i++) sum += value(i);
    return sum;
}

KitState KitNextState(KitState state) { return state == KitStateIdle ? KitStateBusy : KitStateIdle; }
