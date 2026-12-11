package com.example.firstapp_luismunoz; // Leave your existing package name here

import android.Manifest;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Bundle;
import android.telephony.SmsManager;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

public class MainActivity extends AppCompatActivity {

    private DatabaseHelper dbHelper;
    private CustomAdapter adapter;
    private RecyclerView recyclerView;
    private Button buttonAddItem;
    private static final int SMS_PERMISSION_CODE = 100;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        dbHelper = new DatabaseHelper(this);
        recyclerView = findViewById(R.id.recycler_view);
        buttonAddItem = findViewById(R.id.button_add_item);

        // Set up the grid layout (2 columns)
        recyclerView.setLayoutManager(new GridLayoutManager(this, 2));
        adapter = new CustomAdapter(this, dbHelper.getAllItems());
        recyclerView.setAdapter(adapter);

        buttonAddItem.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // Hardcoded item for demonstration. You can attach this to an input dialog later.
                String testItemName = "Apples";
                String testItemQty = "0"; // Low inventory!

                boolean success = dbHelper.insertItem(testItemName, testItemQty);
                if (success) {
                    Toast.makeText(MainActivity.this, "Item Added", Toast.LENGTH_SHORT).show();
                    refreshGrid(); // Update UI

                    // Trigger SMS alert if quantity is low
                    if (testItemQty.equals("0")) {
                        checkPermissionAndSendSMS("5551234567", "Alert: " + testItemName + " is out of stock!");
                    }
                }
            }
        });
    }

    private void refreshGrid() {
        Cursor newCursor = dbHelper.getAllItems();
        adapter.swapCursor(newCursor);
    }

    // --- SMS Logic ---
    private void checkPermissionAndSendSMS(String phoneNumber, String message) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            sendSMS(phoneNumber, message); // Already have permission
        } else {
            // Request permission
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.SEND_SMS}, SMS_PERMISSION_CODE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == SMS_PERMISSION_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                // Permission granted by user just now
                sendSMS("5551234567", "Alert: Inventory is out of stock!");
            } else {
                // Permission denied by user
                Toast.makeText(this, "SMS notifications are disabled by user.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void sendSMS(String phoneNumber, String message) {
        try {
            SmsManager smsManager = SmsManager.getDefault();
            smsManager.sendTextMessage(phoneNumber, null, message, null, null);
            Toast.makeText(this, "Low Inventory SMS Alert Sent!", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "SMS failed to send.", Toast.LENGTH_SHORT).show();
            e.printStackTrace();
        }
    }
}