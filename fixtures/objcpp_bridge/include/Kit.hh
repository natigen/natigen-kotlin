// Self-contained, so the case also runs where there is no Apple SDK.
#include "Engine.hpp"

#pragma clang assume_nonnull begin

#define KIT_LIMIT 8

@protocol NSObject
@end
__attribute__((objc_root_class))
@interface NSObject <NSObject>
@end
@class NSString;

enum KitDoor : long { KitDoorOpen = 1, KitDoorClosed = 2 };
typedef struct KitSize { double width; double height; } KitSize;
typedef void (^KitHandler)(NSString *_Nullable name, long count);

extern "C" NSString *const KitOpened;
extern "C" long KitCount(void);
int kitSecret(const demo::Engine &engine);

@class Kit;

@protocol KitDelegate <NSObject>
- (void)kit:(Kit *)kit didStart:(demo::Engine *)engine;
@optional
@property (nonatomic, readonly) long priority;
@end

@interface Kit<Item> : NSObject
@property (nonatomic, getter=isOpen) bool open;
@property (nonatomic, readonly) demo::Mode mode;
@property (nonatomic, weak, nullable) id<KitDelegate> delegate;
@property (nonatomic, copy, nullable) KitHandler handler;
- (instancetype)init __attribute__((unavailable));
- (instancetype)initWithEngine:(const demo::Engine &)engine;
- (void)replaceEngine:(demo::Engine)engine;
- (KitSize)size;
- (KitDoor)door;
- (nullable Item)first;
+ (NSString *)describe:(NSString *)format, ...;
@end

@interface Kit (Cleaning)
- (long)clean;
@end

#pragma clang assume_nonnull end
