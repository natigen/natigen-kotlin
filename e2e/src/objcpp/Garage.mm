#import "Garage.hh"

NSString *const GarageOpenedNotification = @"GarageOpened";
NSInteger GarageCount(void) { return 2; }
int garageSecret(const demo::Engine &engine) { return engine.power(); }

@implementation Garage {
    std::unique_ptr<demo::Engine> _engine;
}

+ (Garage *)shared {
    static Garage *shared = [[Garage alloc] initWithEngine:demo::Engine(1)];
    return shared;
}
- (instancetype)initWithEngine:(const demo::Engine &)engine {
    if ((self = [super init])) _engine.reset(new demo::Engine(engine));
    return self;
}
- (demo::Engine *)engine { return _engine.get(); }
- (void)replaceEngine:(std::unique_ptr<demo::Engine>)engine { _engine = std::move(engine); }
- (std::vector<int>)history { return {1, 2}; }
- (void)setMode:(demo::Mode)mode animated:(BOOL)animated {
    _mode = mode;
    if (self.handler) self.handler(self.title, animated);
    [self.delegate garage:self didStart:_engine.get()];
}
- (GarageSize)size { return {2, 3}; }
- (GarageDoor)door { return GarageDoorClosed; }
- (void)enumerate:(void (^)(NSString *, BOOL *))block {
    BOOL stop = NO;
    for (NSString *name in self.names) {
        block(name, &stop);
        if (stop) return;
    }
}
- (NSArray<NSString *> *)names { return @[ @"a", @"b", @"c" ]; }
+ (NSString *)describe:(NSString *)format, ... { return format; }

@end

@implementation Garage (Cleaning)
- (NSInteger)cleanWithLights:(GarageLights)lights { return (NSInteger)lights; }
@end

@implementation Box
- (id)first { return @"first"; }
@end
