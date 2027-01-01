// Renders the app icon: a geometric "Ü" on the brand green, drawn without fonts.
// Run from apps/ios: swift tools/app-icon.swift Ustami/Assets.xcassets/AppIcon.appiconset/AppIcon.png
// Google Play takes 512 pixels with an alpha channel: swift tools/app-icon.swift ../android/store/icon-512.png google-play
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let size = 1024
let output = CommandLine.arguments.dropFirst().first ?? "AppIcon.png"
let googlePlay = CommandLine.arguments.dropFirst(2).first == "google-play"
let pixels = googlePlay ? 512 : size

func rgb(_ r: Int, _ g: Int, _ b: Int) -> CGColor {
    CGColor(srgbRed: CGFloat(r) / 255, green: CGFloat(g) / 255, blue: CGFloat(b) / 255, alpha: 1)
}

let space = CGColorSpace(name: CGColorSpace.sRGB)!
// App Store icons must be opaque.
let context = CGContext(data: nil, width: pixels, height: pixels, bitsPerComponent: 8, bytesPerRow: 0, space: space,
                        bitmapInfo: (googlePlay ? CGImageAlphaInfo.premultipliedLast : .noneSkipLast).rawValue)!
context.scaleBy(x: CGFloat(pixels) / CGFloat(size), y: CGFloat(pixels) / CGFloat(size))
// Draw in a top-left coordinate system.
context.translateBy(x: 0, y: CGFloat(size))
context.scaleBy(x: 1, y: -1)

// Background: the brand green (#0B6049) with a slightly lighter top.
let gradient = CGGradient(colorsSpace: space, colors: [rgb(16, 116, 89), rgb(11, 96, 73), rgb(8, 78, 59)] as CFArray,
                          locations: [0, 0.55, 1])!
context.drawLinearGradient(gradient, start: CGPoint(x: 0, y: 0), end: CGPoint(x: 0, y: size), options: [])

let stroke: CGFloat = 150
let left: CGFloat = 322, right: CGFloat = 702
let legTop: CGFloat = 432, arcCenter: CGFloat = 607
let dotCenter: CGFloat = 227

// The U: two legs joined by a half circle, with round ends.
let u = CGMutablePath()
u.move(to: CGPoint(x: left, y: legTop))
u.addLine(to: CGPoint(x: left, y: arcCenter))
u.addArc(center: CGPoint(x: (left + right) / 2, y: arcCenter), radius: (right - left) / 2,
         startAngle: .pi, endAngle: 0, clockwise: true)
u.addLine(to: CGPoint(x: right, y: legTop))
context.addPath(u)
context.setStrokeColor(rgb(242, 245, 238))
context.setLineWidth(stroke)
context.setLineCap(.round)
context.setLineJoin(.round)
context.strokePath()

// The umlaut: two dots above the legs in the light accent of the dark theme.
context.setFillColor(rgb(150, 216, 183))
for x in [left, right] {
    context.fillEllipse(in: CGRect(x: x - stroke / 2, y: dotCenter - stroke / 2, width: stroke, height: stroke))
}

let image = context.makeImage()!
let url = URL(fileURLWithPath: output)
let destination = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(destination, image, nil)
guard CGImageDestinationFinalize(destination) else { fatalError("Could not write \(output)") }
print("Wrote \(output)")
