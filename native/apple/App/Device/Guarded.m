#import "Guarded.h"

NSError *LulloGuarded(void (NS_NOESCAPE ^work)(void)) {
    @try { work(); return nil; }
    @catch (NSException *e) { return [NSError errorWithDomain:e.name code:-1 userInfo:@{NSLocalizedDescriptionKey: e.reason ?: @""}]; }
}
