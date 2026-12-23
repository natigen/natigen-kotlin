#import <Foundation/Foundation.h>

#include "Engine.hpp"

#include <memory>
#include <vector>

NS_ASSUME_NONNULL_BEGIN

#define GARAGE_LIMIT 8

typedef NS_ENUM(NSInteger, GarageDoor) { GarageDoorOpen = 1, GarageDoorClosed = 2 };
typedef NS_OPTIONS(NSUInteger, GarageLights) { GarageLightsFront = 1 << 0, GarageLightsBack = 1 << 1 };
typedef struct GarageSize { double width; double height; } GarageSize;
typedef void (^GarageHandler)(NSString *_Nullable name, NSInteger count);

FOUNDATION_EXPORT NSString *const GarageOpenedNotification;
FOUNDATION_EXPORT NSInteger GarageCount(void);
int garageSecret(const demo::Engine &engine);

@class Garage;

@protocol GarageDelegate <NSObject>
- (void)garage:(Garage *)garage didStart:(demo::Engine *)engine;
@optional
- (BOOL)garageShouldOpen:(Garage *)garage;
@property (nonatomic, readonly) NSInteger priority;
@end

@interface Garage : NSObject

@property (nonatomic, copy, nullable) NSString *title;
@property (nonatomic, getter=isOpen) BOOL open;
@property (nonatomic, readonly) demo::Mode mode;
@property (nonatomic, weak, nullable) id<GarageDelegate> delegate;
@property (nonatomic, copy, nullable) GarageHandler handler;
@property (class, nonatomic, readonly) Garage *shared;

- (instancetype)init NS_UNAVAILABLE;
- (instancetype)initWithEngine:(const demo::Engine &)engine NS_DESIGNATED_INITIALIZER;
- (demo::Engine *)engine;
- (void)replaceEngine:(std::unique_ptr<demo::Engine>)engine;
- (std::vector<int>)history;
- (void)setMode:(demo::Mode)mode animated:(BOOL)animated;
- (GarageSize)size;
- (GarageDoor)door;
- (void)enumerate:(void (^)(NSString *name, BOOL *stop))block;
- (NSArray<NSString *> *)names;
+ (NSString *)describe:(NSString *)format, ...;

@end

@interface Garage (Cleaning)
- (NSInteger)cleanWithLights:(GarageLights)lights;
@end

@interface Box<ObjectType> : NSObject
- (nullable ObjectType)first;
@end

NS_ASSUME_NONNULL_END
