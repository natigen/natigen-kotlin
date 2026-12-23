#import <Foundation/Foundation.h>

typedef NS_ENUM(NSInteger, KitState) { KitStateIdle, KitStateBusy };
// Two consecutive values: only the macro says that this is a flag set.
typedef NS_OPTIONS(NSUInteger, KitOptions) { KitOptionsFast = 1, KitOptionsQuiet = 2 };

FOUNDATION_EXPORT KitState KitNextState(KitState state);
