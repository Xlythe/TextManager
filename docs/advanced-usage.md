# Advanced usage

The [getting started guide](../README.md) covers sending, receiving and reading messages.

## Choose a SIM

Use `usingSubscription()` when the user picks a specific line.

```java
manager.send("On my way").usingSubscription(subscriptionId).to(contact);
```

To look up a number, call `manager.lookupContact(number)`. If you already know which SIM received a message, use `manager.lookupContact(number, subscriptionId)`. TextManager checks the device contacts and, where available, the SIM phonebook. Both use `READ_CONTACTS`.

## Send multiple attachments

```java
manager.send("Friday night", new ImageAttachment(photoUri))
        .addAttachment(new FileAttachment(contactCardUri, "text/vcard"))
        .subject("Concert")
        .to("+14155550100", "+14155550101");
```

Use `FileAttachment` when you want to keep the original bytes and MIME type. Carriers can limit message sizes and accepted formats. Use `text.getAttachments()` to read all the parts of a received message.

## Request delivery reports

```java
manager.send("See you soon").requestSmsDeliveryReports(true).to(contact);
manager.send(new ImageAttachment(photoUri)).requestMmsReports(true, false).to(contact);
```

The two MMS arguments request delivery and read reports, respectively. This example requests delivery only. Reports depend on carrier and recipient support.

For MMS, listen for `TextReceiver.ACTION_MMS_REPORT` with an unexported receiver. Match `message_id` to `manager.getMmsDetails(sentMessage).messageId` when available. A group message can produce a separate report for each recipient.

If the sender requests a read report and the user agrees, call `manager.sendMmsReadReport(text, false)` on a background thread when the message is read. Pass `true` before deleting an unread message.

## Support older phones

TextManager selects the MMS transport automatically. If your app supports API 20 or earlier, add these permissions to its manifest for MMS and message storage.

```xml
<uses-permission android:name="android.permission.INTERNET" android:maxSdkVersion="20" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
<uses-permission android:name="android.permission.CHANGE_NETWORK_STATE" android:maxSdkVersion="20" />
<uses-permission android:name="android.permission.READ_APN_SETTINGS" android:maxSdkVersion="16" />
<uses-permission android:name="android.permission.WRITE_SMS" android:maxSdkVersion="18" />
```

If your app already uses the internet, keep its existing unrestricted `INTERNET` permission.

On API 14–18, the built-in messaging app usually downloads incoming MMS. Only enable the following option in `res/values/bools.xml` if your app handles those downloads itself. Running both downloaders can duplicate messages.

```xml
<resources>
    <bool name="textmanager_handle_legacy_mms_push">true</bool>
</resources>
```
