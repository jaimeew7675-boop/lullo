import SwiftUI
/// Temporary: a form with nothing of Lullo's in it.
struct Plain: View { @State private var on = false; @State private var t = ""; @State private var n = 0
    var body: some View { Button("Open") { on = true }.sheet(isPresented: $on) { VStack(spacing: 40) { TextField("Amount", text: $t).textFieldStyle(.roundedBorder).keyboardType(.decimalPad); Button("Press") { n += 1 }; Text("Pressed \(n)") }.padding(60) } } }
