#define KIT_ENUM(type, name) enum name : type name; enum name : type
#define KIT_OPTIONS(type, name) enum __attribute__((flag_enum)) name : type name; enum name : type

typedef signed char BOOL;
typedef float KitFloat2 __attribute__((ext_vector_type(2)));
typedef float KitFloat3 __attribute__((ext_vector_type(3)));
typedef float KitFloat4 __attribute__((ext_vector_type(4)));

typedef KIT_ENUM(long, KitState) { KitStateIdle, KitStateBusy };
typedef KIT_OPTIONS(unsigned long, KitOptions) { KitOptionsA = 1, KitOptionsB = 2 };

@protocol NSObject
@end
@protocol NSCopying
@end
__attribute__((objc_root_class))
@interface NSObject <NSObject>
@end
@interface NSString : NSObject
@end
@interface NSError : NSObject
@end
