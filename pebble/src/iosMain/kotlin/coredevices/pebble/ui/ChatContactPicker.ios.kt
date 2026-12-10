package coredevices.pebble.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import coredevices.pebble.config.topmostViewController
import platform.Contacts.CNContactFormatter
import platform.Contacts.CNContactFormatterStyle
import platform.Contacts.CNContactPhoneNumbersKey
import platform.Contacts.CNContactProperty
import platform.Contacts.CNPhoneNumber
import platform.ContactsUI.CNContactPickerDelegateProtocol
import platform.ContactsUI.CNContactPickerViewController
import platform.Foundation.NSPredicate
import platform.darwin.NSObject

// The picker only keeps a weak reference to its delegate; this keeps it alive until it answers.
private var pickerDelegate: CNContactPickerDelegateProtocol? = null

/** Needs no Contacts permission: the user picks one phone number, and only that is shared. */
@Composable
actual fun rememberSystemChatContactPicker(onPicked: (name: String, number: String) -> Unit): (() -> Unit)? {
    val currentOnPicked = rememberUpdatedState(onPicked)
    return remember {
        {
            val picker = CNContactPickerViewController()
            picker.displayedPropertyKeys = listOf(CNContactPhoneNumbersKey)
            picker.predicateForEnablingContact = NSPredicate.predicateWithFormat("phoneNumbers.@count > 0", argumentArray = null)
            val delegate = object : NSObject(), CNContactPickerDelegateProtocol {
                override fun contactPicker(picker: CNContactPickerViewController, didSelectContactProperty: CNContactProperty) {
                    pickerDelegate = null
                    val number = (didSelectContactProperty.value as? CNPhoneNumber)?.stringValue ?: return
                    val name = CNContactFormatter.stringFromContact(
                        didSelectContactProperty.contact,
                        CNContactFormatterStyle.CNContactFormatterStyleFullName,
                    ) ?: number
                    currentOnPicked.value(name, number)
                }

                override fun contactPickerDidCancel(picker: CNContactPickerViewController) {
                    pickerDelegate = null
                }
            }
            pickerDelegate = delegate
            picker.delegate = delegate
            topmostViewController()?.presentViewController(picker, animated = true, completion = null)
        }
    }
}
