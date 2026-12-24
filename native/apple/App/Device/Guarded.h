#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN
/// Runs `work`. Apple's sound engine reports some failures (no output yet, a route that just vanished) by raising an exception,
/// which Swift can't catch and which would end the app. This turns it into an error. The objects used in `work` must be thrown away afterwards.
NSError *_Nullable LulloGuarded(void (NS_NOESCAPE ^work)(void));
NS_ASSUME_NONNULL_END
