Android Text Manager
====================

TextManager makes it easy to read, send and receive SMS and MMS on Android.

Where to Download
-----------------
```groovy
dependencies {
  implementation 'com.xlythe:android-text-manager:2.1.0'
}
```

Getting Started
---------------
Get an instance of TextManager.

```java
TextManager manager = TextManager.getInstance(context);
```

Reading Messages
----------------
On a background thread, you can get conversations and messages as lists.

```java
List<Thread> threads = manager.getThreads().get();
List<Text> messages = manager.getMessages(thread).get();
```

You can also search across conversations. On the UI thread, pass a callback.

```java
manager.search("dinner").get(messages -> {
    // Show the matching messages.
});
```

If you prefer cursors, close them when you're done.

```java
Thread.ThreadCursor threads = manager.getThreadCursor();
Text.TextCursor messages = manager.getMessageCursor(thread);
```

You can read the message and look up its sender on a background thread.

```java
Contact sender = manager.getSender(text).get();
text.getBody();
text.getAttachments();
text.getTimestamp();
```

To display a phone number, let TextManager pick the dialing region.

```java
String formatted = PhoneNumbers.format(context, number);
```

Sending Messages
----------------
Use the same method for SMS and MMS. TextManager chooses how to send the message.

```java
manager.send("Hello!").to("+14155550100");
manager.send(new ImageAttachment(photoUri)).to("+14155550100", "+14155550101");
manager.send("Look at this!", new VideoAttachment(videoUri)).to(contact);
```

To reply, pass the conversation or the original message. TextManager handles group replies for you.

```java
manager.send("See you there!").to(thread);
manager.send("Thanks!").to(text);
```

Receiving Messages
------------------
Extend `TextReceiver` to get incoming messages.

```java
public class MessageReceiver extends TextReceiver {
    @Override
    public void onMessageReceived(Context context, Text text) {
        // Show a notification or update the conversation.
    }
}
```

Register your receiver inside `<application>` in your manifest.

```xml
<receiver android:name=".MessageReceiver" android:exported="false">
    <intent-filter>
        <action android:name="com.xlythe.textmanager.text.ACTION_TEXT_RECEIVED" />
    </intent-filter>
</receiver>
```

Permissions
-----------
Declare and request only the permissions your app uses.

```xml
<!-- Send messages -->
<uses-permission android:name="android.permission.SEND_SMS" />

<!-- Read conversations -->
<uses-permission android:name="android.permission.READ_SMS" />

<!-- Receive messages -->
<uses-permission android:name="android.permission.RECEIVE_SMS" />
<uses-permission android:name="android.permission.RECEIVE_MMS" />

<!-- Look up contact names and photos -->
<uses-permission android:name="android.permission.READ_CONTACTS" />
```

For incoming SMS and MMS, have your app request the default SMS role and provide a composer for `ACTION_SENDTO`. TextManager registers the delivery receivers for you.

See [Advanced usage](docs/advanced-usage.md) for delivery reports, SIM selection and MMS setup on older phones.

License
-------

    Licensed under the Apache License, Version 2.0 (the "License");
    you may not use this file except in compliance with the License.
    You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

    Unless required by applicable law or agreed to in writing, software
    distributed under the License is distributed on an "AS IS" BASIS,
    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
    See the License for the specific language governing permissions and
    limitations under the License.
