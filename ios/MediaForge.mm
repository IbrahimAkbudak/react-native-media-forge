#import "MediaForge.h"
#import <AVFoundation/AVFoundation.h>
#import <UIKit/UIKit.h>

@implementation MediaForge

- (NSNumber *)multiply:(double)a b:(double)b {
    NSNumber *result = @(a * b);
    return result;
}

- (void)createVideo:(NSString *)imagePath
           duration:(double)duration
            resolve:(RCTPromiseResolveBlock)resolve
             reject:(RCTPromiseRejectBlock)reject {
    
    dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT, 0), ^{
        @try {
            // Load image
            UIImage *image = [UIImage imageWithContentsOfFile:imagePath];
            if (!image) {
                reject(@"ERROR", [NSString stringWithFormat:@"Failed to load image at: %@", imagePath], nil);
                return;
            }
            
            // Video settings
            CGSize videoSize = image.size;
            NSInteger frameRate = 30;
            NSInteger totalFrames = (NSInteger)(duration * frameRate);
            
            // Create temporary output path
            NSString *outputPath = [NSTemporaryDirectory() stringByAppendingPathComponent:
                                   [NSString stringWithFormat:@"output_%ld.mp4", (long)[[NSDate date] timeIntervalSince1970]]];
            NSURL *outputURL = [NSURL fileURLWithPath:outputPath];
            
            // Remove existing file
            [[NSFileManager defaultManager] removeItemAtURL:outputURL error:nil];
            
            // Create video writer
            NSError *error = nil;
            AVAssetWriter *videoWriter = [[AVAssetWriter alloc] initWithURL:outputURL
                                                                   fileType:AVFileTypeMPEG4
                                                                      error:&error];
            if (error) {
                reject(@"ERROR", @"Failed to create video writer", error);
                return;
            }
            
            // Video settings
            NSDictionary *videoSettings = @{
                AVVideoCodecKey: AVVideoCodecTypeH264,
                AVVideoWidthKey: @((NSInteger)videoSize.width),
                AVVideoHeightKey: @((NSInteger)videoSize.height),
                AVVideoCompressionPropertiesKey: @{
                    AVVideoAverageBitRateKey: @(2000000), // 2 Mbps
                    AVVideoExpectedSourceFrameRateKey: @(frameRate),
                    AVVideoMaxKeyFrameIntervalKey: @(frameRate), // I-frame every 1 second
                }
            };
            
            AVAssetWriterInput *writerInput = [AVAssetWriterInput assetWriterInputWithMediaType:AVMediaTypeVideo
                                                                                  outputSettings:videoSettings];
            writerInput.expectsMediaDataInRealTime = NO;
            
            // Pixel buffer adaptor
            NSDictionary *pixelBufferAttributes = @{
                (NSString *)kCVPixelBufferPixelFormatTypeKey: @(kCVPixelFormatType_32ARGB),
                (NSString *)kCVPixelBufferWidthKey: @((NSInteger)videoSize.width),
                (NSString *)kCVPixelBufferHeightKey: @((NSInteger)videoSize.height)
            };
            
            AVAssetWriterInputPixelBufferAdaptor *adaptor = [AVAssetWriterInputPixelBufferAdaptor
                                                            assetWriterInputPixelBufferAdaptorWithAssetWriterInput:writerInput
                                                            sourcePixelBufferAttributes:pixelBufferAttributes];
            
            [videoWriter addInput:writerInput];
            
            // Start writing
            if (![videoWriter startWriting]) {
                reject(@"ERROR", @"Failed to start writing", videoWriter.error);
                return;
            }
            
            [videoWriter startSessionAtSourceTime:kCMTimeZero];
            
            // Create pixel buffer from image
            CVPixelBufferRef pixelBuffer = [self pixelBufferFromImage:image size:videoSize];
            if (!pixelBuffer) {
                reject(@"ERROR", @"Failed to create pixel buffer", nil);
                return;
            }
            
            // Write frames
            dispatch_semaphore_t semaphore = dispatch_semaphore_create(0);
            __block BOOL success = YES;
            
            [writerInput requestMediaDataWhenReadyOnQueue:dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT, 0)
                                               usingBlock:^{
                NSInteger frameIndex = 0;
                
                while (frameIndex < totalFrames) {
                    if ([writerInput isReadyForMoreMediaData]) {
                        CMTime presentationTime = CMTimeMake(frameIndex, frameRate);
                        
                        if (![adaptor appendPixelBuffer:pixelBuffer withPresentationTime:presentationTime]) {
                            success = NO;
                            break;
                        }
                        
                        frameIndex++;
                    } else {
                        [NSThread sleepForTimeInterval:0.01];
                    }
                }
                
                [writerInput markAsFinished];
                dispatch_semaphore_signal(semaphore);
            }];
            
            // Wait for completion
            dispatch_semaphore_wait(semaphore, DISPATCH_TIME_FOREVER);
            CVPixelBufferRelease(pixelBuffer);
            
            if (!success) {
                reject(@"ERROR", @"Failed to append frames", nil);
                return;
            }
            
            // Finish writing
            [videoWriter finishWritingWithCompletionHandler:^{
                if (videoWriter.status == AVAssetWriterStatusCompleted) {
                    resolve(outputPath);
                } else {
                    reject(@"ERROR", @"Failed to finish writing", videoWriter.error);
                }
            }];
            
        } @catch (NSException *exception) {
            reject(@"ERROR", exception.reason, nil);
        }
    });
}

- (CVPixelBufferRef)pixelBufferFromImage:(UIImage *)image size:(CGSize)size {
    NSDictionary *options = @{
        (NSString *)kCVPixelBufferCGImageCompatibilityKey: @YES,
        (NSString *)kCVPixelBufferCGBitmapContextCompatibilityKey: @YES
    };
    
    CVPixelBufferRef pixelBuffer = NULL;
    CVReturn status = CVPixelBufferCreate(kCFAllocatorDefault,
                                         size.width,
                                         size.height,
                                         kCVPixelFormatType_32ARGB,
                                         (__bridge CFDictionaryRef)options,
                                         &pixelBuffer);
    
    if (status != kCVReturnSuccess || !pixelBuffer) {
        return NULL;
    }
    
    CVPixelBufferLockBaseAddress(pixelBuffer, 0);
    void *pixelData = CVPixelBufferGetBaseAddress(pixelBuffer);
    
    CGColorSpaceRef colorSpace = CGColorSpaceCreateDeviceRGB();
    CGContextRef context = CGBitmapContextCreate(pixelData,
                                                size.width,
                                                size.height,
                                                8,
                                                CVPixelBufferGetBytesPerRow(pixelBuffer),
                                                colorSpace,
                                                kCGImageAlphaNoneSkipFirst);
    
    CGContextDrawImage(context, CGRectMake(0, 0, size.width, size.height), image.CGImage);
    
    CGColorSpaceRelease(colorSpace);
    CGContextRelease(context);
    CVPixelBufferUnlockBaseAddress(pixelBuffer, 0);
    
    return pixelBuffer;
}

- (void)createSlideshow:(NSArray<NSString *> *)imagePaths
       durationPerImage:(double)durationPerImage
                resolve:(RCTPromiseResolveBlock)resolve
                 reject:(RCTPromiseRejectBlock)reject {
    
    dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT, 0), ^{
        @try {
            if (!imagePaths || imagePaths.count == 0) {
                reject(@"ERROR", @"No images provided", nil);
                return;
            }
            
            // Load first image to get dimensions
            UIImage *firstImage = [UIImage imageWithContentsOfFile:imagePaths[0]];
            if (!firstImage) {
                reject(@"ERROR", [NSString stringWithFormat:@"Failed to load first image at: %@", imagePaths[0]], nil);
                return;
            }
            
            // Video settings
            CGSize videoSize = firstImage.size;
            NSInteger frameRate = 30;
            NSInteger framesPerImage = (NSInteger)(durationPerImage * frameRate);
            NSInteger totalFrames = framesPerImage * imagePaths.count;
            
            // Create temporary output path
            NSString *outputPath = [NSTemporaryDirectory() stringByAppendingPathComponent:
                                   [NSString stringWithFormat:@"slideshow_%ld.mp4", (long)[[NSDate date] timeIntervalSince1970]]];
            NSURL *outputURL = [NSURL fileURLWithPath:outputPath];
            
            // Remove existing file
            [[NSFileManager defaultManager] removeItemAtURL:outputURL error:nil];
            
            // Create video writer
            NSError *error = nil;
            AVAssetWriter *videoWriter = [[AVAssetWriter alloc] initWithURL:outputURL
                                                                   fileType:AVFileTypeMPEG4
                                                                      error:&error];
            if (error) {
                reject(@"ERROR", @"Failed to create video writer", error);
                return;
            }
            
            // Video settings
            NSDictionary *videoSettings = @{
                AVVideoCodecKey: AVVideoCodecTypeH264,
                AVVideoWidthKey: @((NSInteger)videoSize.width),
                AVVideoHeightKey: @((NSInteger)videoSize.height),
                AVVideoCompressionPropertiesKey: @{
                    AVVideoAverageBitRateKey: @(2000000),
                    AVVideoExpectedSourceFrameRateKey: @(frameRate),
                    AVVideoMaxKeyFrameIntervalKey: @(frameRate),
                }
            };
            
            AVAssetWriterInput *writerInput = [AVAssetWriterInput assetWriterInputWithMediaType:AVMediaTypeVideo
                                                                                  outputSettings:videoSettings];
            writerInput.expectsMediaDataInRealTime = NO;
            
            // Pixel buffer adaptor
            NSDictionary *pixelBufferAttributes = @{
                (NSString *)kCVPixelBufferPixelFormatTypeKey: @(kCVPixelFormatType_32ARGB),
                (NSString *)kCVPixelBufferWidthKey: @((NSInteger)videoSize.width),
                (NSString *)kCVPixelBufferHeightKey: @((NSInteger)videoSize.height)
            };
            
            AVAssetWriterInputPixelBufferAdaptor *adaptor = [AVAssetWriterInputPixelBufferAdaptor
                                                            assetWriterInputPixelBufferAdaptorWithAssetWriterInput:writerInput
                                                            sourcePixelBufferAttributes:pixelBufferAttributes];
            
            [videoWriter addInput:writerInput];
            
            // Start writing
            if (![videoWriter startWriting]) {
                reject(@"ERROR", @"Failed to start writing", videoWriter.error);
                return;
            }
            
            [videoWriter startSessionAtSourceTime:kCMTimeZero];
            
            // Write frames
            dispatch_semaphore_t semaphore = dispatch_semaphore_create(0);
            __block BOOL success = YES;
            
            [writerInput requestMediaDataWhenReadyOnQueue:dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT, 0)
                                               usingBlock:^{
                NSInteger frameIndex = 0;
                NSInteger currentImageIndex = 0;
                NSInteger currentImageFrameCount = 0;
                UIImage *currentImage = firstImage;
                CVPixelBufferRef currentPixelBuffer = [self pixelBufferFromImage:currentImage size:videoSize];
                
                while (frameIndex < totalFrames) {
                    if ([writerInput isReadyForMoreMediaData]) {
                        // Switch to next image if needed
                        if (currentImageFrameCount >= framesPerImage && currentImageIndex < imagePaths.count - 1) {
                            CVPixelBufferRelease(currentPixelBuffer);
                            currentImageIndex++;
                            currentImage = [UIImage imageWithContentsOfFile:imagePaths[currentImageIndex]];
                            if (!currentImage) {
                                success = NO;
                                break;
                            }
                            currentPixelBuffer = [self pixelBufferFromImage:currentImage size:videoSize];
                            currentImageFrameCount = 0;
                        }
                        
                        CMTime presentationTime = CMTimeMake(frameIndex, frameRate);
                        
                        if (![adaptor appendPixelBuffer:currentPixelBuffer withPresentationTime:presentationTime]) {
                            success = NO;
                            break;
                        }
                        
                        frameIndex++;
                        currentImageFrameCount++;
                    } else {
                        [NSThread sleepForTimeInterval:0.01];
                    }
                }
                
                CVPixelBufferRelease(currentPixelBuffer);
                [writerInput markAsFinished];
                dispatch_semaphore_signal(semaphore);
            }];
            
            // Wait for completion
            dispatch_semaphore_wait(semaphore, DISPATCH_TIME_FOREVER);
            
            if (!success) {
                reject(@"ERROR", @"Failed to append frames", nil);
                return;
            }
            
            // Finish writing
            [videoWriter finishWritingWithCompletionHandler:^{
                if (videoWriter.status == AVAssetWriterStatusCompleted) {
                    resolve(outputPath);
                } else {
                    reject(@"ERROR", @"Failed to finish writing", videoWriter.error);
                }
            }];
            
        } @catch (NSException *exception) {
            reject(@"ERROR", exception.reason, nil);
        }
    });
}

- (void)trimVideo:(NSString *)videoPath
        startTime:(double)startTime
          endTime:(double)endTime
          resolve:(RCTPromiseResolveBlock)resolve
           reject:(RCTPromiseRejectBlock)reject {
    
    dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT, 0), ^{
        @try {
            NSURL *videoURL = [NSURL fileURLWithPath:videoPath];
            AVAsset *asset = [AVAsset assetWithURL:videoURL];
            
            CMTime start = CMTimeMakeWithSeconds(startTime, 600);
            CMTime end = CMTimeMakeWithSeconds(endTime, 600);
            CMTimeRange timeRange = CMTimeRangeMake(start, CMTimeSubtract(end, start));
            
            NSString *outputPath = [NSTemporaryDirectory() stringByAppendingPathComponent:
                                   [NSString stringWithFormat:@"trimmed_%ld.mp4", (long)[[NSDate date] timeIntervalSince1970]]];
            NSURL *outputURL = [NSURL fileURLWithPath:outputPath];
            
            [[NSFileManager defaultManager] removeItemAtURL:outputURL error:nil];
            
            AVAssetExportSession *exportSession = [[AVAssetExportSession alloc] initWithAsset:asset
                                                                                   presetName:AVAssetExportPresetHighestQuality];
            exportSession.outputURL = outputURL;
            exportSession.outputFileType = AVFileTypeMPEG4;
            exportSession.timeRange = timeRange;
            
            [exportSession exportAsynchronouslyWithCompletionHandler:^{
                if (exportSession.status == AVAssetExportSessionStatusCompleted) {
                    resolve(outputPath);
                } else {
                    reject(@"ERROR", exportSession.error.localizedDescription, exportSession.error);
                }
            }];
            
        } @catch (NSException *exception) {
            reject(@"ERROR", exception.reason, nil);
        }
    });
}

- (void)mergeVideos:(NSArray<NSString *> *)videoPaths
            resolve:(RCTPromiseResolveBlock)resolve
             reject:(RCTPromiseRejectBlock)reject {
    
    dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT, 0), ^{
        @try {
            if (!videoPaths || videoPaths.count == 0) {
                reject(@"ERROR", @"No videos provided", nil);
                return;
            }
            
            AVMutableComposition *composition = [AVMutableComposition composition];
            AVMutableCompositionTrack *videoTrack = [composition addMutableTrackWithMediaType:AVMediaTypeVideo
                                                                              preferredTrackID:kCMPersistentTrackID_Invalid];
            AVMutableCompositionTrack *audioTrack = [composition addMutableTrackWithMediaType:AVMediaTypeAudio
                                                                              preferredTrackID:kCMPersistentTrackID_Invalid];
            
            CMTime currentTime = kCMTimeZero;
            
            for (NSString *videoPath in videoPaths) {
                NSURL *videoURL = [NSURL fileURLWithPath:videoPath];
                AVAsset *asset = [AVAsset assetWithURL:videoURL];
                
                AVAssetTrack *assetVideoTrack = [[asset tracksWithMediaType:AVMediaTypeVideo] firstObject];
                AVAssetTrack *assetAudioTrack = [[asset tracksWithMediaType:AVMediaTypeAudio] firstObject];
                
                CMTime duration = asset.duration;
                CMTimeRange timeRange = CMTimeRangeMake(kCMTimeZero, duration);
                
                if (assetVideoTrack) {
                    [videoTrack insertTimeRange:timeRange
                                        ofTrack:assetVideoTrack
                                         atTime:currentTime
                                          error:nil];
                }
                
                if (assetAudioTrack) {
                    [audioTrack insertTimeRange:timeRange
                                        ofTrack:assetAudioTrack
                                         atTime:currentTime
                                          error:nil];
                }
                
                currentTime = CMTimeAdd(currentTime, duration);
            }
            
            NSString *outputPath = [NSTemporaryDirectory() stringByAppendingPathComponent:
                                   [NSString stringWithFormat:@"merged_%ld.mp4", (long)[[NSDate date] timeIntervalSince1970]]];
            NSURL *outputURL = [NSURL fileURLWithPath:outputPath];
            
            [[NSFileManager defaultManager] removeItemAtURL:outputURL error:nil];
            
            AVAssetExportSession *exportSession = [[AVAssetExportSession alloc] initWithAsset:composition
                                                                                   presetName:AVAssetExportPresetHighestQuality];
            exportSession.outputURL = outputURL;
            exportSession.outputFileType = AVFileTypeMPEG4;
            
            [exportSession exportAsynchronouslyWithCompletionHandler:^{
                if (exportSession.status == AVAssetExportSessionStatusCompleted) {
                    resolve(outputPath);
                } else {
                    reject(@"ERROR", exportSession.error.localizedDescription, exportSession.error);
                }
            }];
            
        } @catch (NSException *exception) {
            reject(@"ERROR", exception.reason, nil);
        }
    });
}

- (void)compressVideo:(NSString *)videoPath
              quality:(NSString *)quality
              resolve:(RCTPromiseResolveBlock)resolve
               reject:(RCTPromiseRejectBlock)reject {
    
    dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT, 0), ^{
        @try {
            NSURL *videoURL = [NSURL fileURLWithPath:videoPath];
            AVAsset *asset = [AVAsset assetWithURL:videoURL];
            
            NSString *presetName;
            if ([quality isEqualToString:@"low"]) {
                presetName = AVAssetExportPresetLowQuality;
            } else if ([quality isEqualToString:@"medium"]) {
                presetName = AVAssetExportPresetMediumQuality;
            } else {
                presetName = AVAssetExportPresetHighQuality;
            }
            
            NSString *outputPath = [NSTemporaryDirectory() stringByAppendingPathComponent:
                                   [NSString stringWithFormat:@"compressed_%ld.mp4", (long)[[NSDate date] timeIntervalSince1970]]];
            NSURL *outputURL = [NSURL fileURLWithPath:outputPath];
            
            [[NSFileManager defaultManager] removeItemAtURL:outputURL error:nil];
            
            AVAssetExportSession *exportSession = [[AVAssetExportSession alloc] initWithAsset:asset
                                                                                   presetName:presetName];
            exportSession.outputURL = outputURL;
            exportSession.outputFileType = AVFileTypeMPEG4;
            
            [exportSession exportAsynchronouslyWithCompletionHandler:^{
                if (exportSession.status == AVAssetExportSessionStatusCompleted) {
                    resolve(outputPath);
                } else {
                    reject(@"ERROR", exportSession.error.localizedDescription, exportSession.error);
                }
            }];
            
        } @catch (NSException *exception) {
            reject(@"ERROR", exception.reason, nil);
        }
    });
}

- (void)mergeAudioVideo:(NSString *)videoPath
              audioPath:(NSString *)audioPath
                resolve:(RCTPromiseResolveBlock)resolve
                 reject:(RCTPromiseRejectBlock)reject {
    
    dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT, 0), ^{
        @try {
            NSURL *videoURL = [NSURL fileURLWithPath:videoPath];
            NSURL *audioURL = [NSURL fileURLWithPath:audioPath];
            
            AVAsset *videoAsset = [AVAsset assetWithURL:videoURL];
            AVAsset *audioAsset = [AVAsset assetWithURL:audioURL];
            
            AVMutableComposition *composition = [AVMutableComposition composition];
            
            // Add video track
            AVMutableCompositionTrack *videoTrack = [composition addMutableTrackWithMediaType:AVMediaTypeVideo
                                                                              preferredTrackID:kCMPersistentTrackID_Invalid];
            AVAssetTrack *assetVideoTrack = [[videoAsset tracksWithMediaType:AVMediaTypeVideo] firstObject];
            
            if (assetVideoTrack) {
                [videoTrack insertTimeRange:CMTimeRangeMake(kCMTimeZero, videoAsset.duration)
                                    ofTrack:assetVideoTrack
                                     atTime:kCMTimeZero
                                      error:nil];
            }
            
            // Add audio track
            AVMutableCompositionTrack *audioTrack = [composition addMutableTrackWithMediaType:AVMediaTypeAudio
                                                                              preferredTrackID:kCMPersistentTrackID_Invalid];
            AVAssetTrack *assetAudioTrack = [[audioAsset tracksWithMediaType:AVMediaTypeAudio] firstObject];
            
            if (assetAudioTrack) {
                [audioTrack insertTimeRange:CMTimeRangeMake(kCMTimeZero, audioAsset.duration)
                                    ofTrack:assetAudioTrack
                                     atTime:kCMTimeZero
                                      error:nil];
            }
            
            NSString *outputPath = [NSTemporaryDirectory() stringByAppendingPathComponent:
                                   [NSString stringWithFormat:@"merged_av_%ld.mp4", (long)[[NSDate date] timeIntervalSince1970]]];
            NSURL *outputURL = [NSURL fileURLWithPath:outputPath];
            
            [[NSFileManager defaultManager] removeItemAtURL:outputURL error:nil];
            
            AVAssetExportSession *exportSession = [[AVAssetExportSession alloc] initWithAsset:composition
                                                                                   presetName:AVAssetExportPresetHighestQuality];
            exportSession.outputURL = outputURL;
            exportSession.outputFileType = AVFileTypeMPEG4;
            
            [exportSession exportAsynchronouslyWithCompletionHandler:^{
                if (exportSession.status == AVAssetExportSessionStatusCompleted) {
                    resolve(outputPath);
                } else {
                    reject(@"ERROR", exportSession.error.localizedDescription, exportSession.error);
                }
            }];
            
        } @catch (NSException *exception) {
            reject(@"ERROR", exception.reason, nil);
        }
    });
}

- (void)extractAudio:(NSString *)videoPath
             resolve:(RCTPromiseResolveBlock)resolve
              reject:(RCTPromiseRejectBlock)reject {
    
    dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT, 0), ^{
        @try {
            NSURL *videoURL = [NSURL fileURLWithPath:videoPath];
            AVAsset *asset = [AVAsset assetWithURL:videoURL];
            
            AVAssetTrack *audioTrack = [[asset tracksWithMediaType:AVMediaTypeAudio] firstObject];
            if (!audioTrack) {
                reject(@"ERROR", @"No audio track found in video", nil);
                return;
            }
            
            AVMutableComposition *composition = [AVMutableComposition composition];
            AVMutableCompositionTrack *compositionAudioTrack = [composition addMutableTrackWithMediaType:AVMediaTypeAudio
                                                                                         preferredTrackID:kCMPersistentTrackID_Invalid];
            
            [compositionAudioTrack insertTimeRange:CMTimeRangeMake(kCMTimeZero, asset.duration)
                                           ofTrack:audioTrack
                                            atTime:kCMTimeZero
                                             error:nil];
            
            NSString *outputPath = [NSTemporaryDirectory() stringByAppendingPathComponent:
                                   [NSString stringWithFormat:@"extracted_audio_%ld.m4a", (long)[[NSDate date] timeIntervalSince1970]]];
            NSURL *outputURL = [NSURL fileURLWithPath:outputPath];
            
            [[NSFileManager defaultManager] removeItemAtURL:outputURL error:nil];
            
            AVAssetExportSession *exportSession = [[AVAssetExportSession alloc] initWithAsset:composition
                                                                                   presetName:AVAssetExportPresetAppleM4A];
            exportSession.outputURL = outputURL;
            exportSession.outputFileType = AVFileTypeAppleM4A;
            
            [exportSession exportAsynchronouslyWithCompletionHandler:^{
                if (exportSession.status == AVAssetExportSessionStatusCompleted) {
                    resolve(outputPath);
                } else {
                    reject(@"ERROR", exportSession.error.localizedDescription, exportSession.error);
                }
            }];
            
        } @catch (NSException *exception) {
            reject(@"ERROR", exception.reason, nil);
        }
    });
}

- (std::shared_ptr<facebook::react::TurboModule>)getTurboModule:
    (const facebook::react::ObjCTurboModule::InitParams &)params
{
    return std::make_shared<facebook::react::NativeMediaForgeSpecJSI>(params);
}

+ (NSString *)moduleName
{
  return @"MediaForge";
}

@end
